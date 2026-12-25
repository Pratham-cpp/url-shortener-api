package com.example.shortener.ask;

import java.util.List;

import com.example.shortener.ask.AskService.Answer;
import com.example.shortener.common.CurrentUser;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AskController {

	private final AskService asks;

	AskController(AskService asks) {
		this.asks = asks;
	}

	@PostMapping("/api/v1/analytics/ask")
	AskResponse ask(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AskRequest request) {
		Answer answer = asks.ask(CurrentUser.id(jwt), request.question());
		return new AskResponse(answer.sql(), answer.result().columns(), answer.result().rows());
	}

	record AskRequest(@NotBlank @Size(max = 500) String question) {
	}

	record AskResponse(String sql, List<String> columns, List<List<Object>> rows) {
	}
}
