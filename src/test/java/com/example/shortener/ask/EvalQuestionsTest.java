package com.example.shortener.ask;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.example.shortener.IntegrationTest;
import com.example.shortener.ask.EvalData.Question;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import tools.jackson.databind.json.JsonMapper;

/**
 * Checks the evaluation itself, without calling the model: every expected answer must be what a
 * hand-written query returns. A wrong answer key would make the score meaningless.
 */
@IntegrationTest
class EvalQuestionsTest {

	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	JsonMapper json;

	@Test
	void expectedAnswersAreCorrect() throws Exception {
		List<Question> questions = EvalData.questions(json);
		assertThat(questions).hasSizeGreaterThanOrEqualTo(20);
		long user = EvalData.seed(jdbc);
		NamedParameterJdbcTemplate named = new NamedParameterJdbcTemplate(jdbc);
		for (Question question : questions) {
			if (question.refused()) {
				continue;
			}
			List<List<Object>> rows = named.query(question.referenceSql(), Map.of("user_id", user), (row, n) -> {
				List<Object> values = new ArrayList<>();
				for (int i = 1; i <= row.getMetaData().getColumnCount(); i++) {
					values.add(row.getObject(i));
				}
				return values;
			});
			assertThat(question.matches(rows)).as("%s expected %s but the reference SQL gives %s", question.question(),
					question.expected(), rows).isTrue();
		}
	}
}
