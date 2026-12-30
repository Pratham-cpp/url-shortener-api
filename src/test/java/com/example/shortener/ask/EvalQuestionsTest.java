package com.example.shortener.ask;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.example.shortener.IntegrationTest;
import com.example.shortener.ask.EvalData.Question;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import tools.jackson.databind.json.JsonMapper;

/**
 * Checks the evaluation itself, without calling the model: every expected answer must be what a
 * hand-written query returns. A wrong answer key would make the score meaningless. The queries take
 * the real path through the guard and the read-only user, which must not get in their way.
 */
@IntegrationTest
class EvalQuestionsTest {

	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	SqlGuard guard;
	@Autowired
	ReadOnlyQueryRunner runner;
	@Autowired
	JsonMapper json;

	@Test
	void expectedAnswersAreCorrect() throws Exception {
		List<Question> questions = EvalData.questions(json);
		assertThat(questions).hasSizeGreaterThanOrEqualTo(20);
		long user = EvalData.seed(jdbc);
		for (Question question : questions) {
			if (question.refused()) {
				continue;
			}
			List<List<Object>> rows = runner.run(guard.check(question.referenceSql()), user).rows();
			assertThat(question.matches(rows)).as("%s expected %s but the reference SQL gives %s", question.question(),
					question.expected(), rows).isTrue();
		}
	}
}
