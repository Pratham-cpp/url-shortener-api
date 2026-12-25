package com.example.shortener.link;

/** Writes a positive number with the digits 0-9, A-Z and a-z. Different numbers give different text. */
final class Base62 {

	private static final String DIGITS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

	private Base62() {
	}

	static String encode(long number) {
		if (number < 0) {
			throw new IllegalArgumentException("Cannot encode a negative number");
		}
		StringBuilder reversed = new StringBuilder();
		do {
			reversed.append(DIGITS.charAt((int) (number % 62)));
			number /= 62;
		}
		while (number > 0);
		return reversed.reverse().toString();
	}
}
