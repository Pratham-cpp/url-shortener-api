package com.example.shortener.ask;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariDataSource;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** A second, tiny connection pool that logs in as the read-only database user. */
@Configuration
@ConditionalOnExpression("!'${app.analytics-db.username}'.isBlank()")
class AnalyticsDatabaseConfig {

	/** defaultCandidate = false keeps JPA, Flyway and JdbcTemplate on the main data source. */
	@Bean(defaultCandidate = false)
	DataSource analyticsDataSource(JdbcConnectionDetails mainDatabase,
			@Value("${app.analytics-db.username}") String username, @Value("${app.analytics-db.password}") String password) {
		HikariDataSource pool = new HikariDataSource();
		pool.setPoolName("analytics");
		pool.setJdbcUrl(mainDatabase.getJdbcUrl()); // same database, different user
		pool.setUsername(username);
		pool.setPassword(password);
		pool.setReadOnly(true);
		pool.setMaximumPoolSize(2);              // a few slow questions must not use up all connections
		pool.setMinimumIdle(0);
		pool.setInitializationFailTimeout(-1);   // a problem here must not stop redirects from starting
		return pool;
	}
}
