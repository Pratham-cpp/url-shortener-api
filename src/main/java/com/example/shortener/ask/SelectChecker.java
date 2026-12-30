package com.example.shortener.ask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.sf.jsqlparser.expression.Alias;
import net.sf.jsqlparser.expression.DateUnitExpression;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.JdbcNamedParameter;
import net.sf.jsqlparser.expression.LongValue;
import net.sf.jsqlparser.expression.StringValue;
import net.sf.jsqlparser.expression.operators.conditional.AndExpression;
import net.sf.jsqlparser.expression.operators.relational.ComparisonOperator;
import net.sf.jsqlparser.expression.operators.relational.EqualsTo;
import net.sf.jsqlparser.expression.operators.relational.InExpression;
import net.sf.jsqlparser.expression.operators.relational.ParenthesedExpressionList;
import net.sf.jsqlparser.schema.Column;
import net.sf.jsqlparser.schema.Table;
import net.sf.jsqlparser.statement.select.Distinct;
import net.sf.jsqlparser.statement.select.FromItem;
import net.sf.jsqlparser.statement.select.GroupByElement;
import net.sf.jsqlparser.statement.select.Join;
import net.sf.jsqlparser.statement.select.Limit;
import net.sf.jsqlparser.statement.select.Offset;
import net.sf.jsqlparser.statement.select.OrderByElement;
import net.sf.jsqlparser.statement.select.ParenthesedSelect;
import net.sf.jsqlparser.statement.select.PlainSelect;
import net.sf.jsqlparser.statement.select.Select;
import net.sf.jsqlparser.statement.select.SelectItem;
import net.sf.jsqlparser.statement.select.SetOperationList;
import net.sf.jsqlparser.statement.select.WithItem;

/**
 * Walks one parsed query for {@link SqlGuard}. Every SELECT in it, however deeply nested, must
 * follow these rules on its own:
 *
 * <ul>
 * <li>it reads only {@code links}, {@code click_events} and subqueries that were checked too;</li>
 * <li>each {@code links} has the condition {@code user_id = :user_id};</li>
 * <li>each {@code click_events} is tied to the id of a link that belongs to the user.</li>
 * </ul>
 *
 * <p>The parser knows far more SQL than we want to allow. So each step rebuilds the clause from only
 * the parts it checked, and refuses the query if that differs from the original. Anything nobody
 * thought of (FOR UPDATE, INTO, table hints ...) shows up as a difference. See {@link #same}.
 */
class SelectChecker {

	/** The tables that may be read, with their columns. The same list is in the prompt and in V6. */
	private static final Map<String, List<String>> TABLES = Map.of(
			"links", List.of("id", "user_id", "short_code", "original_url", "created_at", "expires_at", "is_active"),
			"click_events", List.of("id", "link_id", "clicked_at", "country", "referrer", "user_agent"));

	/**
	 * Something in FROM. {@code table} is null for a subquery. The map says for each column whether
	 * its value is certain to be the id of one of the user's own links.
	 */
	record Source(String table, Map<String, Boolean> columns) {

		static Source of(String table) {
			Map<String, Boolean> columns = new LinkedHashMap<>();
			// Certain only because every links in the query must have the user condition.
			TABLES.get(table).forEach(column -> columns.put(column, table.equals("links") && column.equals("id")));
			return new Source(table, columns);
		}
	}

	/** The names one SELECT can use. A subquery also sees those of the query around it. */
	record Scope(Scope outer, Map<String, Source> sources) {
	}

	/** One result column: its name, or null, and whether it is certain to be an own link's id. */
	private record Output(String name, boolean ownLinkId) {
	}

	private final Map<Select, List<Output>> outputs = new IdentityHashMap<>();
	private final ExpressionChecker expressions = new ExpressionChecker(this);
	private boolean sawUserFilter;

	boolean sawUserFilter() {
		return sawUserFilter;
	}

	/** @param with the WITH queries that can be used here, by name */
	void check(Select select, Scope outer, Map<String, Source> with) {
		Map<String, Source> visible = new HashMap<>(with);
		if (select.getWithItemsList() != null) {
			for (WithItem<?> item : select.getWithItemsList()) {
				addWithQuery(item, visible);
			}
		}
		List<Output> output = switch (select) {
			case PlainSelect plain -> checkPlain(plain, new Scope(outer, new LinkedHashMap<>()), visible);
			case SetOperationList union -> checkUnion(union, outer, visible);
			case ParenthesedSelect parens -> {
				check(parens.getSelect(), outer, visible);
				same(parens, "(" + parens.getSelect() + ")");
				yield outputs.get(parens.getSelect());
			}
			default -> throw new UnsafeSqlException("This kind of query is not allowed");
		};
		outputs.put(select, output);
	}

	/** A subquery used as a value. It can use the names of the query around it. */
	void checkSubquery(ParenthesedSelect subquery, Scope outer) {
		// WITH queries are not passed on: rarely needed, and a name that is not known is refused.
		check(subquery, outer, Map.of());
	}

	/** Tells whether a checked subquery returns nothing but ids of the user's own links. */
	private boolean returnsOwnLinkIds(Expression subquery) {
		return subquery instanceof Select select && outputs.get(select).size() == 1 && outputs.get(select).getFirst().ownLinkId();
	}

	private void addWithQuery(WithItem<?> item, Map<String, Source> visible) {
		String name = plainName(item.getAliasName());
		// WITH x AS (DELETE ... RETURNING ...) is a write inside a SELECT.
		if (!(item.getParenthesedStatement() instanceof ParenthesedSelect body)) {
			throw new UnsafeSqlException("Only SELECT is allowed inside WITH");
		}
		if (TABLES.containsKey(name) || visible.containsKey(name)) {
			throw new UnsafeSqlException("The name " + name + " is already taken");
		}
		check(body, null, visible);
		same(item, item.getAliasName() + " AS " + body);
		visible.put(name, asSource(body));
	}

	private List<Output> checkUnion(SetOperationList union, Scope outer, Map<String, Source> with) {
		List<Output> result = null;
		for (Select branch : union.getSelects()) {
			check(branch, outer, with);
			List<Output> output = outputs.get(branch);
			if (result == null) {
				result = new ArrayList<>(output);
			}
			if (result.size() != output.size()) {
				throw new UnsafeSqlException("All parts of a UNION need the same number of columns");
			}
			for (int i = 0; i < result.size(); i++) {
				result.set(i, new Output(result.get(i).name(), result.get(i).ownLinkId() && output.get(i).ownLinkId()));
			}
		}
		// ORDER BY after a UNION can only use the names of the result.
		checkOrderBy(union.getOrderByElements(), new Scope(null, Map.of()), result);
		SetOperationList copy = new SetOperationList();
		copy.setBracketsOpsAndSelects(union.getSelects(), union.getOperations());
		copySharedParts(union, copy);
		same(union, copy);
		return result;
	}

	private List<Output> checkPlain(PlainSelect select, Scope scope, Map<String, Source> with) {
		addSource(select.getFromItem(), scope, with);
		List<Join> joins = select.getJoins() == null ? List.of() : select.getJoins();
		joins.forEach(join -> addSource(join.getRightItem(), scope, with));
		joins.forEach(join -> checkJoin(join, scope));

		List<Output> output = checkSelectItems(select.getSelectItems(), scope);
		checkOptional(select.getWhere(), scope);
		checkOptional(select.getHaving(), scope);
		checkGroupBy(select.getGroupBy(), scope, output);
		checkOrderBy(select.getOrderByElements(), scope, output);

		PlainSelect copy = new PlainSelect();
		copy.setSelectItems(select.getSelectItems());
		copy.setDistinct(select.getDistinct() == null ? null : new Distinct());
		copy.setFromItem(select.getFromItem());
		copy.setJoins(select.getJoins());
		copy.setWhere(select.getWhere());
		copy.setGroupByElement(select.getGroupBy());
		copy.setHaving(select.getHaving());
		copySharedParts(select, copy);
		same(select, copy);

		requireOwnData(select, joins, scope);
		return output;
	}

	private void copySharedParts(Select from, Select to) {
		to.setWithItemsList(from.getWithItemsList());
		to.setOrderByElements(from.getOrderByElements());
		if (from.getLimit() != null) { // may hold a subquery, so do not look inside: SqlGuard sets its own
			Limit limit = new Limit();
			limit.setRowCount(number(from.getLimit().getRowCount()));
			to.setLimit(limit);
		}
		if (from.getOffset() != null) {
			to.setOffset(new Offset().withOffset(number(from.getOffset().getOffset())));
		}
	}

	private static Expression number(Expression value) {
		if (value instanceof LongValue) {
			return value;
		}
		throw new UnsafeSqlException("LIMIT and OFFSET must be plain numbers");
	}

	// ---- FROM and JOIN ----

	private void addSource(FromItem item, Scope scope, Map<String, Source> with) {
		if (item == null) {
			return; // SELECT without FROM reads nothing
		}
		String name;
		Source source;
		if (item instanceof Table table) {
			String tableName = plainName(table.getName());
			// A new Table has only a name: no schema such as pg_catalog, no hint, no sampling.
			Table copy = new Table(table.getName());
			copy.setAlias(plainAlias(table.getAlias()));
			same(table, copy);
			source = TABLES.containsKey(tableName) ? Source.of(tableName) : with.get(tableName);
			if (source == null) {
				throw new UnsafeSqlException("The table " + tableName + " is not allowed");
			}
			name = table.getAlias() == null ? tableName : plainName(table.getAlias().getName());
		}
		else if (item instanceof ParenthesedSelect subquery && subquery.getAlias() != null) {
			Alias alias = plainAlias(subquery.getAlias());
			subquery.setAlias(null); // so that the subquery is checked like any other
			check(subquery, null, with);
			subquery.setAlias(alias);
			name = plainName(alias.getName());
			source = asSource(subquery);
		}
		else {
			throw new UnsafeSqlException("Only tables and named subqueries are allowed in FROM");
		}
		if (scope.sources().put(name, source) != null) {
			throw new UnsafeSqlException("The name " + name + " is used twice");
		}
	}

	/** Every column needs a name we know, otherwise PostgreSQL would pick one and we could confuse it. */
	private Source asSource(Select checked) {
		Map<String, Boolean> columns = new LinkedHashMap<>();
		for (Output output : outputs.get(checked)) {
			if (output.name() == null || columns.put(output.name(), output.ownLinkId()) != null) {
				throw new UnsafeSqlException("Every column of a subquery needs its own name");
			}
		}
		return new Source(null, columns);
	}

	/** Allows inner, LEFT and CROSS joins. Others differ from the copy. */
	private void checkJoin(Join join, Scope scope) {
		Join copy = new Join();
		copy.setSimple(join.isSimple());
		copy.setCross(join.isCross());
		copy.setInner(join.isInner());
		copy.setLeft(join.isLeft());
		copy.setOuter(join.isLeft() && join.isOuter());
		copy.setFromItem(join.getRightItem());
		for (Expression on : join.getOnExpressions()) {
			expressions.check(on, scope);
			copy.addOnExpression(on);
		}
		if (join.getOnExpressions().size() > 1) {
			throw new UnsafeSqlException("A join can have only one ON");
		}
		same(join, copy);
	}

	// ---- The other clauses ----

	private List<Output> checkSelectItems(List<SelectItem<?>> items, Scope scope) {
		List<Output> result = new ArrayList<>();
		for (SelectItem<?> item : items) {
			Expression value = item.getExpression();
			expressions.check(value, scope); // refuses * and l.*
			Alias alias = plainAlias(item.getAlias());
			same(item, alias == null ? value : value.toString() + alias);
			Column plain = asColumn(value);
			String name = alias != null ? plainName(alias.getName()) : plain != null ? plainName(plain.getColumnName()) : null;
			boolean clickLink = value instanceof Column column && column.getColumnName().equalsIgnoreCase("link_id")
					&& "click_events".equals(resolve(column, scope).table());
			result.add(new Output(name, clickLink || isOwnLinkId(value, scope)));
		}
		return result;
	}

	private void checkGroupBy(GroupByElement groupBy, Scope scope, List<Output> output) {
		if (groupBy == null) {
			return;
		}
		for (Expression value : groupBy.getGroupByExpressionList()) {
			checkValueOrAlias(value, scope, output);
		}
		GroupByElement copy = new GroupByElement();
		copy.setGroupByExpressions(groupBy.getGroupByExpressionList());
		same(groupBy, copy); // no GROUPING SETS
	}

	void checkOrderBy(List<OrderByElement> elements, Scope scope, List<?> output) {
		if (elements == null) {
			return;
		}
		for (OrderByElement element : elements) {
			checkValueOrAlias(element.getExpression(), scope, output);
			OrderByElement copy = new OrderByElement();
			copy.setExpression(element.getExpression());
			copy.setAsc(element.isAsc());
			copy.setAscDescPresent(element.isAscDescPresent());
			copy.setNullOrdering(element.getNullOrdering());
			same(element, copy);
		}
	}

	/** ORDER BY and GROUP BY may also name a result column, as in "ORDER BY clicks". */
	private void checkValueOrAlias(Expression value, Scope scope, List<?> output) {
		boolean alias = asColumn(value) != null && output.stream()
			.anyMatch(column -> column instanceof Output o && o.name() != null && value.toString().equalsIgnoreCase(o.name()));
		if (!alias) {
			expressions.check(value, scope);
		}
	}

	private void checkOptional(Expression value, Scope scope) {
		if (value != null) {
			expressions.check(value, scope);
		}
	}

	// ---- Only the user's own rows ----

	/**
	 * A condition protects us only if no row can get past it: it must be joined by AND to
	 * everything else in WHERE, or in the ON of an inner join. "... OR true" fails here because the
	 * condition is then inside an OR.
	 */
	private void requireOwnData(PlainSelect select, List<Join> joins, Scope scope) {
		List<Expression> certain = conditions(select.getWhere());
		List<Expression> certainForClicks = new ArrayList<>();
		for (Join join : joins) {
			if (join.getOnExpressions().isEmpty()) {
				continue;
			}
			List<Expression> on = conditions(join.getOnExpression());
			if (!join.isLeft()) {
				certain.addAll(on);
			}
			else {
				// LEFT JOIN keeps rows of the left side even if ON is false. So ON only limits the
				// table being joined. (links on the right is fine too: its own user condition, required
				// below, removes the rows in which ON was false.)
				Source right = scope.sources().get(nameOf(join.getRightItem()));
				on.stream().filter(e -> "links".equals(right.table()) || isClickOfOwnLink(e, right, scope)).forEach(certainForClicks::add);
			}
			join.setOnExpressions(List.of(joinByAnd(on)));
		}
		certainForClicks.addAll(certain);
		for (Map.Entry<String, Source> entry : scope.sources().entrySet()) {
			Source source = entry.getValue();
			if ("links".equals(source.table())) {
				if (certain.stream().noneMatch(e -> isUserFilter(e, source, scope))) {
					throw new UnsafeSqlException("Missing condition: " + entry.getKey() + ".user_id = :user_id");
				}
				sawUserFilter = true;
			}
			if ("click_events".equals(source.table()) && certainForClicks.stream().noneMatch(e -> isClickOfOwnLink(e, source, scope))) {
				throw new UnsafeSqlException("The clicks in " + entry.getKey() + " are not joined to the user's own links");
			}
		}
		if (select.getWhere() != null) {
			select.setWhere(joinByAnd(conditions(select.getWhere())));
		}
	}

	private static String nameOf(FromItem item) {
		return plainName(item.getAlias() != null ? item.getAlias().getName() : ((Table) item).getName());
	}

	/** links.user_id = :user_id, either way round. */
	private boolean isUserFilter(Expression e, Source links, Scope scope) {
		return e instanceof EqualsTo equal
				&& (isColumn(equal.getLeftExpression(), "user_id", links, scope) && equal.getRightExpression() instanceof JdbcNamedParameter
						|| isColumn(equal.getRightExpression(), "user_id", links, scope) && equal.getLeftExpression() instanceof JdbcNamedParameter);
	}

	/** click_events.link_id = (id of an own link), either way round, or link_id IN (SELECT own ids). */
	private boolean isClickOfOwnLink(Expression e, Source clicks, Scope scope) {
		if (e instanceof InExpression in) {
			return !in.isNot() && isColumn(in.getLeftExpression(), "link_id", clicks, scope) && returnsOwnLinkIds(in.getRightExpression());
		}
		return e instanceof EqualsTo equal
				&& (isColumn(equal.getLeftExpression(), "link_id", clicks, scope) && isOwnLinkId(equal.getRightExpression(), scope)
						|| isColumn(equal.getRightExpression(), "link_id", clicks, scope) && isOwnLinkId(equal.getLeftExpression(), scope));
	}

	private boolean isColumn(Expression e, String name, Source source, Scope scope) {
		return e instanceof Column column && column.getColumnName().equalsIgnoreCase(name) && resolve(column, scope) == source;
	}

	private boolean isOwnLinkId(Expression e, Scope scope) {
		return e instanceof Column column && resolve(column, scope).columns().get(plainName(column.getColumnName()));
	}

	/** Splits "a AND (b AND c)" into a, b, c. */
	private static List<Expression> conditions(Expression e) {
		List<Expression> result = new ArrayList<>();
		if (e instanceof AndExpression and) {
			result.addAll(conditions(and.getLeftExpression()));
			result.addAll(conditions(and.getRightExpression()));
		}
		else if (e instanceof ParenthesedExpressionList<?> parens && parens.size() == 1) {
			result.addAll(conditions(parens.getFirst()));
		}
		else if (e != null) {
			result.add(e);
		}
		return result;
	}

	/**
	 * Puts parentheses around everything but the simplest comparisons. If PostgreSQL and our parser
	 * ever disagree on operator precedence, the conditions still stay apart from each other.
	 */
	private static Expression joinByAnd(List<Expression> conditions) {
		return conditions.stream()
			.map(e -> e instanceof ComparisonOperator c && isSimple(c.getLeftExpression()) && isSimple(c.getRightExpression())
					? e : new ParenthesedExpressionList<>(e))
			.reduce(AndExpression::new).orElseThrow();
	}

	private static boolean isSimple(Expression e) {
		return e instanceof Column || e instanceof JdbcNamedParameter || e instanceof LongValue || e instanceof StringValue;
	}

	// ---- Names ----

	/** Returns the column, or null. The parser takes a column called day, month ... for a unit of time. */
	static Column asColumn(Expression e) {
		return switch (e) {
			case Column column -> column;
			case DateUnitExpression unit -> new Column(unit.toString());
			default -> null;
		};
	}

	/** Finds the table a column belongs to in the same way PostgreSQL does: innermost query first. */
	Source resolve(Column column, Scope scope) {
		String name = plainName(column.getColumnName());
		String prefix = column.getTable() == null ? null : plainName(column.getTable().getName());
		same(column, prefix == null ? column.getColumnName() : column.getTable().getName() + "." + column.getColumnName());
		for (Scope s = scope; s != null; s = s.outer()) {
			List<Source> found = prefix == null
					? s.sources().values().stream().filter(source -> source.columns().containsKey(name)).toList()
					: s.sources().containsKey(prefix) ? List.of(s.sources().get(prefix)) : List.of();
			if (found.size() == 1 && found.getFirst().columns().containsKey(name)) {
				return found.getFirst();
			}
			if (!found.isEmpty()) {
				break; // ambiguous, or the table has no such column
			}
		}
		throw new UnsafeSqlException("The column " + column + " is not allowed here");
	}

	/** Unquoted names only. PostgreSQL ignores their case, so we compare them in lower case. */
	static String plainName(String name) {
		if (name == null || !name.matches("[A-Za-z_][A-Za-z0-9_]*")) {
			throw new UnsafeSqlException("The name " + name + " is not allowed");
		}
		return name.toLowerCase(Locale.ROOT);
	}

	/** "links l(user_id, id)" would swap the columns' names, so an alias may be a name and nothing else. */
	private static Alias plainAlias(Alias alias) {
		if (alias == null) {
			return null;
		}
		plainName(alias.getName());
		Alias copy = new Alias(alias.getName(), alias.isUseAs());
		same(alias, copy);
		return copy;
	}

	/** Refuses the query if the original contains anything that the checked copy does not. */
	static void same(Object original, Object checked) {
		if (!original.toString().equals(checked.toString())) {
			throw new UnsafeSqlException("This part of the query is not allowed: " + original);
		}
	}
}
