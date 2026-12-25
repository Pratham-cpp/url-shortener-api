package com.example.shortener.ask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import com.example.shortener.IntegrationTest;
import com.example.shortener.TestUsers;
import com.example.shortener.ask.AskService.Answer;
import com.example.shortener.ask.ReadOnlyQueryRunner.QueryResult;
import com.example.shortener.common.ApiException;
import com.example.shortener.user.UserRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/** The path around the guard, with stand-ins for the model, the guard and the runner. */
@IntegrationTest
class AskApiTest {

	@Autowired
	MockMvc mvc;
	@Autowired
	UserRepository users;
	@Autowired
	QueryAuditLog audit;
	@Autowired
	JdbcTemplate jdbc;

	private final SqlGenerator generator = mock(SqlGenerator.class);
	private final SqlGuard guard = mock(SqlGuard.class);
	private final ReadOnlyQueryRunner runner = mock(ReadOnlyQueryRunner.class);

	private AskService service() {
		return new AskService(generator, guard, runner, audit);
	}

	private long newUser() throws Exception {
		String email = TestUsers.uniqueEmail();
		TestUsers.signup(mvc, email);
		return users.findByEmail(email).orElseThrow().getId();
	}

	private Map<String, Object> auditRow(long userId) {
		return jdbc.queryForMap("SELECT * FROM query_audit_log WHERE user_id = ?", userId);
	}

	@Test
	void runsWhatTheGuardReturnedNotWhatTheModelWrote() throws Exception {
		long user = newUser();
		when(generator.generate("q")).thenReturn("raw");
		when(guard.check("raw")).thenReturn("checked");
		when(runner.run("checked", user)).thenReturn(new QueryResult(List.of("clicks"), List.of(List.of(3L))));
		Answer answer = service().ask(user, "q");
		assertThat(answer.sql()).isEqualTo("checked");
		assertThat(auditRow(user)).containsEntry("question", "q").containsEntry("generated_sql", "raw")
			.containsEntry("outcome", "answered").containsEntry("detail", "1 rows");
	}

	@Test
	void refusedSqlNeverReachesTheDatabaseButIsLogged() throws Exception {
		long user = newUser();
		when(generator.generate(any())).thenReturn("DROP TABLE links");
		when(guard.check(any())).thenThrow(new UnsafeSqlException("Only SELECT is allowed"));
		try {
			service().ask(user, "q");
		}
		catch (ApiException e) {
			assertThat(e.getDetails()).containsEntry("sql", "DROP TABLE links");
		}
		verify(runner, never()).run(anyString(), anyLong());
		assertThat(auditRow(user)).containsEntry("outcome", "unsafe_sql").containsEntry("generated_sql", "DROP TABLE links");
	}

	@Test
	void databaseErrorsAreNotShownToTheUser() throws Exception {
		long user = newUser();
		when(generator.generate(any())).thenReturn("raw");
		when(guard.check(any())).thenReturn("checked");
		when(runner.run(any(), anyLong())).thenThrow(new QueryTimeoutException("secret detail"));
		try {
			service().ask(user, "q");
		}
		catch (ApiException e) {
			assertThat(e.getCode()).isEqualTo("query_failed");
			assertThat(e.getMessage()).doesNotContain("secret");
		}
		assertThat(auditRow(user)).containsEntry("outcome", "query_failed");
	}

	@Test
	void endpointNeedsALoginAValidQuestionAndAnApiKey() throws Exception {
		String bearer = TestUsers.signup(mvc);
		mvc.perform(post("/api/v1/analytics/ask").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"q\"}"))
			.andExpect(status().isUnauthorized());
		mvc.perform(post("/api/v1/analytics/ask").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
			.content("{\"question\":\"" + "x".repeat(501) + "\"}")).andExpect(status().isBadRequest());
		mvc.perform(post("/api/v1/analytics/ask").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
			.content("{\"question\":\"q\"}")).andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.code").value("ask_not_configured"));
	}
}
