package com.example.shortener.ask;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

/**
 * TODO (part 9): make this an {@code @IntegrationTest} with the read-only user created in the test
 * container. Call the runner directly with harmful SQL, skipping the guard, to prove that the
 * database refuses it too.
 */
@Disabled("TODO part 9")
class ReadOnlyQueryRunnerTest {

	@Test
	void writesAreRefusedByTheDatabase() {
	}

	@Test
	void theUsersTableCannotBeRead() {
	}

	@Test
	void slowQueriesAreCancelled() {
	}

	@Test
	void theUserIdParameterIsBound() {
	}
}
