package com.example.shortener.ask;

import static com.example.shortener.ask.SelectChecker.same;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.example.shortener.ask.SelectChecker.Scope;

import net.sf.jsqlparser.expression.AnalyticExpression;
import net.sf.jsqlparser.expression.BinaryExpression;
import net.sf.jsqlparser.expression.BooleanValue;
import net.sf.jsqlparser.expression.CaseExpression;
import net.sf.jsqlparser.expression.CastExpression;
import net.sf.jsqlparser.expression.DateTimeLiteralExpression;
import net.sf.jsqlparser.expression.DateUnitExpression;
import net.sf.jsqlparser.expression.DoubleValue;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.ExtractExpression;
import net.sf.jsqlparser.expression.Function;
import net.sf.jsqlparser.expression.IntervalExpression;
import net.sf.jsqlparser.expression.JdbcNamedParameter;
import net.sf.jsqlparser.expression.LongValue;
import net.sf.jsqlparser.expression.NotExpression;
import net.sf.jsqlparser.expression.NullValue;
import net.sf.jsqlparser.expression.SignedExpression;
import net.sf.jsqlparser.expression.StringValue;
import net.sf.jsqlparser.expression.TimeKeyExpression;
import net.sf.jsqlparser.expression.TimezoneExpression;
import net.sf.jsqlparser.expression.WhenClause;
import net.sf.jsqlparser.expression.WindowDefinition;
import net.sf.jsqlparser.expression.operators.relational.Between;
import net.sf.jsqlparser.expression.operators.relational.ExistsExpression;
import net.sf.jsqlparser.expression.operators.relational.ExpressionList;
import net.sf.jsqlparser.expression.operators.relational.InExpression;
import net.sf.jsqlparser.expression.operators.relational.IsBooleanExpression;
import net.sf.jsqlparser.expression.operators.relational.IsNullExpression;
import net.sf.jsqlparser.expression.operators.relational.LikeExpression;
import net.sf.jsqlparser.expression.operators.relational.ParenthesedExpressionList;
import net.sf.jsqlparser.schema.Column;
import net.sf.jsqlparser.statement.select.AllColumns;
import net.sf.jsqlparser.statement.select.ParenthesedSelect;

/**
 * Checks everything that is a value or a condition. Each allowed kind has a case below, which checks
 * the parts and then says what the whole must look like. Every other kind is refused by default.
 */
class ExpressionChecker {

	/**
	 * Functions that only calculate. PostgreSQL has functions that sleep, read files, change settings or
	 * open network connections, so an unknown name is always refused.
	 */
	private static final Set<String> FUNCTIONS = Set.of("count", "sum", "avg", "min", "max", "round", "floor", "ceil",
			"abs", "coalesce", "nullif", "greatest", "least", "now", "date_trunc", "date_part", "to_char", "lower",
			"upper", "length", "split_part", "string_agg", "row_number", "rank", "dense_rank", "lag", "lead");

	/** The type matters too: 'users'::regclass looks up a table in the system catalog. */
	private static final String TYPES = "(date|time|timestamp|timestamptz|interval|text|varchar|int|integer|bigint"
			+ "|numeric|decimal|float|real|double precision|boolean|timestamp with(out)? time zone)( ?\\([0-9]+(, ?[0-9]+)?\\))?";

	private static final Set<String> OPERATORS = Set.of("=", "<>", "!=", "<", "<=", ">", ">=", "+", "-", "*", "/", "%", "||", "AND", "OR");

	/** Without prefixes, dollar quotes or backslashes, all parsers involved agree on where the text ends. */
	private static final String TEXT = "'(?:[^'\\\\]++|'')*+'";

	private final SelectChecker selects;

	ExpressionChecker(SelectChecker selects) {
		this.selects = selects;
	}

	void check(Expression e, Scope scope) {
		switch (e) {
			case Column column -> selects.resolve(column, scope);
			case DateUnitExpression unit -> selects.resolve(SelectChecker.asColumn(unit), scope);
			case JdbcNamedParameter parameter -> same(parameter, ":user_id");
			case LongValue number -> allowIf(number.toString().matches("[0-9]+"), e);
			case DoubleValue number -> allowIf(number.toString().matches("[0-9.]+"), e);
			case StringValue text -> allowIf(text.toString().matches(TEXT), e);
			case NullValue _ -> same(e, "NULL");
			case BooleanValue _ -> allowIf(e.toString().matches("(?i)true|false"), e);
			case TimeKeyExpression _ -> allowIf(e.toString().matches("(?i)current_(date|timestamp)"), e);
			case DateTimeLiteralExpression literal -> allowIf(literal.getValue().matches(TEXT)
					&& literal.toString().matches("(?is)(date|timestamp) .*"), e);
			case IntervalExpression interval -> allowIf(interval.getExpression() == null
					&& interval.toString().matches("(?i)interval '[a-z0-9 :]+'( [a-z]+)?"), e);

			case LikeExpression like -> {
				checkAll(scope, like.getLeftExpression(), like.getRightExpression());
				String word = (like.isNot() ? " NOT " : " ") + like.getLikeKeyWord() + " ";
				allowIf(word.matches("( NOT)? I?LIKE "), e);
				same(e, like.getLeftExpression() + word + like.getRightExpression());
			}
			case BinaryExpression binary -> {
				checkAll(scope, binary.getLeftExpression(), binary.getRightExpression());
				allowIf(OPERATORS.contains(binary.getStringExpression()), e);
				same(e, binary.getLeftExpression() + " " + binary.getStringExpression() + " " + binary.getRightExpression());
			}
			case NotExpression not -> {
				check(not.getExpression(), scope);
				same(e, "NOT " + not.getExpression());
			}
			case SignedExpression signed -> {
				check(signed.getExpression(), scope);
				allowIf(signed.getSign() == '-' || signed.getSign() == '+', e);
				same(e, signed.getSign() + "" + signed.getExpression());
			}
			case IsNullExpression isNull -> {
				check(isNull.getLeftExpression(), scope);
				same(e, isNull.getLeftExpression() + (isNull.isNot() ? " IS NOT NULL" : " IS NULL"));
			}
			case IsBooleanExpression is -> {
				check(is.getLeftExpression(), scope);
				same(e, is.getLeftExpression() + (is.isNot() ? " IS NOT " : " IS ") + (is.isTrue() ? "TRUE" : "FALSE"));
			}
			case Between between -> {
				checkAll(scope, between.getLeftExpression(), between.getBetweenExpressionStart(), between.getBetweenExpressionEnd());
				same(e, between.getLeftExpression() + (between.isNot() ? " NOT BETWEEN " : " BETWEEN ")
						+ between.getBetweenExpressionStart() + " AND " + between.getBetweenExpressionEnd());
			}
			case InExpression in -> {
				checkAll(scope, in.getLeftExpression(), in.getRightExpression());
				allowIf(in.getRightExpression() instanceof ParenthesedSelect || in.getRightExpression() instanceof ParenthesedExpressionList, e);
				same(e, in.getLeftExpression() + (in.isNot() ? " NOT IN " : " IN ") + in.getRightExpression());
			}
			case ExistsExpression exists -> {
				check(exists.getRightExpression(), scope);
				allowIf(exists.getRightExpression() instanceof ParenthesedSelect, e);
				same(e, (exists.isNot() ? "NOT EXISTS " : "EXISTS ") + exists.getRightExpression());
			}
			case ParenthesedExpressionList<?> list -> {
				list.forEach(item -> check(item, scope));
				same(e, "(" + new ExpressionList<>(List.copyOf(list)) + ")");
			}

			case ParenthesedSelect subquery -> selects.checkSubquery(subquery, scope);
			case CaseExpression choice -> checkCase(choice, scope);
			case CastExpression cast -> {
				check(cast.getLeftExpression(), scope);
				String type = cast.getColDataType() == null ? "" : cast.getColDataType().toString();
				allowIf(type.toLowerCase(Locale.ROOT).matches(TYPES), e);
				same(e, cast.isUseCastKeyword() ? "CAST(" + cast.getLeftExpression() + " AS " + type + ")"
						: cast.isImplicitCast() ? type + " " + cast.getLeftExpression() : cast.getLeftExpression() + "::" + type);
			}
			case ExtractExpression extract -> {
				check(extract.getExpression(), scope);
				allowIf(extract.getName().matches("[A-Za-z]+"), e);
				same(e, "EXTRACT(" + extract.getName() + " FROM " + extract.getExpression() + ")");
			}
			case TimezoneExpression timezone -> {
				check(timezone.getLeftExpression(), scope);
				StringBuilder expected = new StringBuilder(timezone.getLeftExpression().toString());
				for (Expression zone : timezone.getTimezoneExpressions()) {
					check(zone, scope);
					expected.append(" AT TIME ZONE ").append(zone);
				}
				same(e, expected);
			}
			case Function function -> checkFunction(function, scope);
			case AnalyticExpression function -> checkAnalytic(function, scope);

			case null, default -> throw new UnsafeSqlException("This part of the query is not allowed: " + e);
		}
	}

	private void checkAll(Scope scope, Expression... parts) {
		for (Expression part : parts) {
			check(part, scope);
		}
	}

	private static void allowIf(boolean allowed, Expression e) {
		if (!allowed) {
			throw new UnsafeSqlException("This part of the query is not allowed: " + e);
		}
	}

	private void checkCase(CaseExpression choice, Scope scope) {
		CaseExpression copy = new CaseExpression();
		if (choice.getSwitchExpression() != null) {
			check(choice.getSwitchExpression(), scope);
			copy.setSwitchExpression(choice.getSwitchExpression());
		}
		for (WhenClause when : choice.getWhenClauses()) {
			checkAll(scope, when.getWhenExpression(), when.getThenExpression());
			same(when, "WHEN " + when.getWhenExpression() + " THEN " + when.getThenExpression());
		}
		copy.setWhenClauses(choice.getWhenClauses());
		if (choice.getElseExpression() != null) {
			check(choice.getElseExpression(), scope);
			copy.setElseExpression(choice.getElseExpression());
		}
		same(choice, copy);
	}

	private void checkFunction(Function function, Scope scope) {
		checkFunctionName(function.getName(), function);
		Function copy = new Function();
		copy.setName(function.getName());
		copy.setDistinct(function.isDistinct());
		if (function.getParameters() != null) {
			for (Expression parameter : function.getParameters()) {
				if (!isCountAll(function.getName(), parameter)) {
					check(parameter, scope);
				}
			}
			copy.setParameters(function.getParameters());
		}
		same(function, copy);
	}

	/** count(*) FILTER (WHERE ...) and rank() OVER (PARTITION BY ... ORDER BY ...). */
	private void checkAnalytic(AnalyticExpression function, Scope scope) {
		checkFunctionName(function.getName(), function);
		AnalyticExpression copy = new AnalyticExpression();
		copy.setName(function.getName());
		copy.setType(function.getType());
		copy.setDistinct(function.isDistinct());
		if (function.getExpression() != null && !isCountAll(function.getName(), function.getExpression())) {
			check(function.getExpression(), scope);
		}
		copy.setExpression(function.getExpression());
		if (function.getOffset() != null) {
			check(function.getOffset(), scope);
			copy.setOffset(function.getOffset());
		}
		if (function.getDefaultValue() != null) {
			check(function.getDefaultValue(), scope);
			copy.setDefaultValue(function.getDefaultValue());
		}
		if (function.getFilterExpression() != null) {
			check(function.getFilterExpression(), scope);
			copy.setFilterExpression(function.getFilterExpression());
		}
		if (function.getWindowDefinition() != null) {
			WindowDefinition window = new WindowDefinition();
			ExpressionList<?> partition = function.getPartitionExpressionList();
			if (partition != null) {
				partition.forEach(value -> check(value, scope));
				window.setPartitionExpressionList(new ExpressionList<>(List.copyOf(partition)), function.isPartitionByBrackets());
			}
			selects.checkOrderBy(function.getOrderByElements(), scope, List.of());
			window.setOrderByElements(function.getOrderByElements());
			copy.setWindowDefinition(window);
		}
		same(function, copy);
	}

	/** The only place where * is fine: count(*) counts rows and shows no column. */
	private static boolean isCountAll(String function, Expression parameter) {
		return function.equalsIgnoreCase("count") && parameter instanceof AllColumns && parameter.toString().equals("*");
	}

	private static void checkFunctionName(String name, Expression e) {
		if (!FUNCTIONS.contains(name.toLowerCase(Locale.ROOT))) {
			throw new UnsafeSqlException("The function " + name + " is not allowed: " + e);
		}
	}
}
