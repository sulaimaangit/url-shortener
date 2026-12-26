package dev.shortener.link;

import java.net.URI;
import java.time.Instant;

import dev.shortener.ShortenerProperties;
import dev.shortener.link.Link.Target;
import dev.shortener.link.LinkService.AliasTakenException;
import dev.shortener.link.UrlRules.InvalidLinkException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class LinkController {

	private static final String CODE = "[A-Za-z0-9_-]{4,32}";

	private final LinkService service;

	private final LinkRepository links;

	private final ClickCounter clicks;

	private final URI baseUrl;

	LinkController(LinkService service, LinkRepository links, ClickCounter clicks, ShortenerProperties properties) {
		this.service = service;
		this.links = links;
		this.clicks = clicks;
		this.baseUrl = properties.baseUrl();
	}

	@PostMapping("/api/links")
	ResponseEntity<LinkView> create(@Valid @RequestBody NewLink request) {
		LinkView link = view(service.create(request.url(), request.alias(), request.expiresAt()));
		return ResponseEntity.created(link.shortUrl()).body(link);
	}

	@GetMapping("/api/links/{code:" + CODE + "}")
	ResponseEntity<LinkView> find(@PathVariable String code) {
		return ResponseEntity.of(links.find(code).map(this::view));
	}

	@GetMapping("/{code:" + CODE + "}")
	ResponseEntity<Void> redirect(@PathVariable String code) {
		Target target = service.resolve(code).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
		if (target.isExpired()) {
			throw new ResponseStatusException(HttpStatus.GONE, "This link has expired");
		}
		clicks.add(code);
		// 302 and no-store, so browsers ask every time. A remembered redirect would not be
		// counted and would still work after the link expired.
		return ResponseEntity.status(HttpStatus.FOUND)
			.location(URI.create(target.url()))
			.cacheControl(CacheControl.noStore())
			.build();
	}

	@ExceptionHandler
	ProblemDetail invalid(InvalidLinkException ex) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
	}

	@ExceptionHandler
	ProblemDetail taken(AliasTakenException ex) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
	}

	private LinkView view(Link link) {
		return new LinkView(link.code(), baseUrl.resolve("/" + link.code()), link.url(), link.createdAt(),
				link.expiresAt(), link.clicks());
	}

	record NewLink(@NotBlank String url, @Pattern(regexp = CODE) String alias, Instant expiresAt) {
	}

	record LinkView(String code, URI shortUrl, String url, Instant createdAt, Instant expiresAt, long clicks) {
	}

}
