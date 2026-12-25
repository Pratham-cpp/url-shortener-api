package com.example.shortener.link;

import java.time.Instant;
import java.util.List;

import com.example.shortener.common.CurrentUser;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/links")
class LinkController {

	private final LinkService links;
	private final String baseUrl;

	LinkController(LinkService links, @Value("${app.base-url}") String baseUrl) {
		this.links = links;
		this.baseUrl = baseUrl;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	LinkResponse create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateLinkRequest request) {
		return toResponse(links.create(CurrentUser.id(jwt), request.url(), request.alias(), request.expiresAt()));
	}

	@GetMapping
	LinkPage list(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "0") @Min(0) int page,
			@RequestParam(defaultValue = "20") @Min(1) int size) {
		Page<Link> result = links.list(CurrentUser.id(jwt), page, size);
		return new LinkPage(result.map(this::toResponse).getContent(), result.getNumber(), result.getSize(),
				result.getTotalElements(), result.getTotalPages());
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void deactivate(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
		links.deactivate(CurrentUser.id(jwt), id);
	}

	private LinkResponse toResponse(Link link) {
		return new LinkResponse(link.getId(), link.getShortCode(), baseUrl + "/" + link.getShortCode(),
				link.getOriginalUrl(), link.getCreatedAt(), link.getExpiresAt(), link.isActive());
	}

	record CreateLinkRequest(
			@NotBlank @Size(max = 2048) String url,
			@Pattern(regexp = "[A-Za-z0-9_-]{3,32}", message = "must be 3 to 32 letters, digits, - or _") String alias,
			Instant expiresAt) {
	}

	record LinkResponse(long id, String shortCode, String shortUrl, String originalUrl, Instant createdAt,
			Instant expiresAt, boolean active) {
	}

	record LinkPage(List<LinkResponse> items, int page, int size, long totalItems, int totalPages) {
	}
}
