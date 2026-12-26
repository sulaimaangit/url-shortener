package dev.shortener.limit;

import dev.shortener.ShortenerProperties;
import dev.shortener.limit.RateLimiter.Decision;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Creating links and reading them have separate limits, because creating costs more. */
@Component
class RateLimitInterceptor implements HandlerInterceptor, WebMvcConfigurer {

	private final RateLimiter limiter;

	private final ShortenerProperties.Limits limits;

	RateLimitInterceptor(RateLimiter limiter, ShortenerProperties properties) {
		this.limiter = limiter;
		this.limits = properties.limits();
	}

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		if (limits.enabled()) {
			registry.addInterceptor(this).excludePathPatterns("/error");
		}
	}

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
		boolean creates = request.getMethod().equals("POST");
		Decision decision = limiter.take((creates ? "create:" : "read:") + request.getRemoteAddr(),
				creates ? limits.create() : limits.read());
		if (!decision.allowed()) {
			throw tooManyRequests(decision);
		}
		return true;
	}

	private static ErrorResponseException tooManyRequests(Decision decision) {
		var error = new ErrorResponseException(HttpStatus.TOO_MANY_REQUESTS);
		// Whole seconds, rounded up: a client that waits this long gets through.
		long seconds = Math.ceilDiv(decision.retryAfter().toMillis(), 1000);
		error.getHeaders().set(HttpHeaders.RETRY_AFTER, String.valueOf(seconds));
		error.setDetail("Too many requests. Try again in " + seconds + " s.");
		return error;
	}

}
