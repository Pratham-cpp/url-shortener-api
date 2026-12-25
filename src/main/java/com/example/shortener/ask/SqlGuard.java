package com.example.shortener.ask;

import com.example.shortener.common.ApiException;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Decides whether generated SQL may run. Written in part 9; until then it refuses everything. */
@Component
class SqlGuard {

	/** Returns SQL that is safe to run, or throws. */
	String check(String sql) {
		throw new ApiException(HttpStatus.NOT_IMPLEMENTED, "guard_not_implemented",
				"The SQL safety guard is not written yet, so nothing is executed");
	}
}
