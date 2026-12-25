package com.example.shortener.link;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

class Base62Test {

	@Test
	void encodesKnownValues() {
		assertThat(Base62.encode(0)).isEqualTo("0");
		assertThat(Base62.encode(61)).isEqualTo("z");
		assertThat(Base62.encode(62)).isEqualTo("10");
		assertThat(Base62.encode(14_776_336)).isEqualTo("10000");
		assertThat(Base62.encode(Long.MAX_VALUE)).hasSize(11);
	}

	@Test
	void neverRepeats() {
		Set<String> seen = new HashSet<>();
		for (long i = 0; i < 100_000; i++) {
			assertThat(seen.add(Base62.encode(i))).isTrue();
		}
	}
}
