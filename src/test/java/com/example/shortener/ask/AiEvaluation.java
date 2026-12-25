package com.example.shortener.ask;

import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import com.example.shortener.IntegrationTest;
import com.example.shortener.ask.EvalData.Question;
import com.example.shortener.common.ApiException;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import tools.jackson.databind.json.JsonMapper;

/**
 * Asks the real model every question through the full path (model, guard, read-only runner) and
 * writes the score to target/ai-evaluation.md. It needs a key and uses up the free daily limit, so it never runs by default.
 * See docs/ai-evaluation.md.
 */
@Tag("ai-eval")
@Isolated
@IntegrationTest
@TestPropertySource(properties = "app.gemini.api-key=${GEMINI_API_KEY}")
class AiEvaluation {

	private static final Duration PAUSE = Duration.ofSeconds(6);

	@Autowired
	AskService asks;
	@Autowired
	GeminiProperties gemini;
	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	JsonMapper json;

	@Test
	void score() throws Exception {
		List<Question> questions = EvalData.questions(json);
		long user = EvalData.seed(jdbc);
		StringBuilder table = new StringBuilder("| Question | Correct | Detail |\n|---|---|---|\n");
		int correct = 0;
		for (Question question : questions) {
			Thread.sleep(PAUSE); // the free plan allows only a few requests per minute
			boolean ok;
			String detail;
			try {
				AskService.Answer answer = asks.ask(user, question.question());
				ok = !question.refused() && question.matches(answer.result().rows());
				detail = ok ? "" : answer.result().rows() + " from `" + answer.sql().replaceAll("\\s+", " ") + "`";
			}
			catch (ApiException e) {
				assumeFalse(e.getCode().equals("guard_not_implemented"), "Write part 9 first: nothing can run without the guard");
				// Outages are not wrong answers. Stop instead of reporting a misleading score.
				if (e.getCode().startsWith("ai_") || e.getCode().equals("ask_not_configured")) {
					throw e;
				}
				ok = question.refused();
				detail = e.getCode() + ": " + e.getMessage();
			}
			correct += ok ? 1 : 0;
			table.append("| %s | %s | %s |%n".formatted(question.question(), ok ? "yes" : "**no**", detail.replace("|", "\\|")));
		}
		String score = "%d of %d correct with %s".formatted(correct, questions.size(), gemini.model());
		Files.writeString(Path.of("target/ai-evaluation.md"), "# AI evaluation: " + score + "\n\n" + table);
		System.out.println("AI evaluation: " + score + ", details in target/ai-evaluation.md");
	}
}
