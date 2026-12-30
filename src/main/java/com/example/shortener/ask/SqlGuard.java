package com.example.shortener.ask;

import java.util.Map;

import net.sf.jsqlparser.JSQLParserException;
import net.sf.jsqlparser.expression.LongValue;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.statement.Statements;
import net.sf.jsqlparser.statement.select.Limit;
import net.sf.jsqlparser.statement.select.Select;

import org.springframework.stereotype.Component;

/**
 * Decides whether generated SQL may run. The model's output is untrusted: a user can try to steer
 * it with the wording of the question. Read docs/part-9-sql-guard.md first.
 *
 * <p>Principle: allow only what is known to be fine and refuse everything else. A list of
 * forbidden things is never complete.
 */
@Component
class SqlGuard {

	static final int MAX_ROWS = 100;

	/** Far more than any real answer needs. Hundreds of nested brackets keep the parser busy for seconds. */
	private static final int MAX_LENGTH = 5_000;
	private static final int MAX_BRACKETS = 100;

	/**
	 * Returns SQL that is safe to run, or throws {@link UnsafeSqlException}. The returned text is
	 * printed from the parsed tree, so what runs is exactly what was checked.
	 */
	String check(String sql) {
		Select select = parseSingleSelect(sql);
		SelectChecker checker = new SelectChecker();
		try {
			checker.check(select, null, Map.of());
		}
		catch (UnsafeSqlException e) {
			throw e;
		}
		catch (RuntimeException | StackOverflowError e) {
			throw new UnsafeSqlException("The query could not be checked"); // in doubt, refuse
		}
		if (!checker.sawUserFilter()) {
			throw new UnsafeSqlException("The query does not filter by the current user");
		}
		limitRows(select);
		return select.toString();
	}

	private static Select parseSingleSelect(String sql) {
		if (sql.length() > MAX_LENGTH || sql.chars().filter(c -> c == '(').count() > MAX_BRACKETS) {
			throw new UnsafeSqlException("The query is too long or complicated");
		}
		Statements statements;
		try {
			statements = CCJSqlParserUtil.parseStatements(sql);
		}
		catch (JSQLParserException | RuntimeException | StackOverflowError e) {
			throw new UnsafeSqlException("The query is not valid SQL"); // cannot be read, so cannot be trusted
		}
		if (statements == null || statements.size() != 1) {
			throw new UnsafeSqlException("Exactly one statement is allowed");
		}
		if (!(statements.getFirst() instanceof Select select)) {
			throw new UnsafeSqlException("Only SELECT is allowed");
		}
		return select;
	}

	/** Adds LIMIT 100, or replaces anything that is not a plain smaller number. */
	private static void limitRows(Select select) {
		Limit limit = select.getLimit();
		if (limit == null) {
			limit = new Limit();
			select.setLimit(limit);
		}
		boolean smallEnough = limit.getRowCount() instanceof LongValue rows
				&& rows.getBigIntegerValue().bitLength() < 32 && rows.getValue() <= MAX_ROWS;
		if (!smallEnough) {
			limit.setRowCount(new LongValue(MAX_ROWS));
		}
	}
}
