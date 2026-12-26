package dev.shortener.link;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;

/**
 * Adds clicks up in memory and saves them once a second. Writing on every redirect would make
 * each one wait for the database, and clicks on a popular link would queue for the same row.
 * The price is that a crash loses up to a second of clicks. A normal stop loses none.
 */
@Component
class ClickCounter {

	private static final Logger log = LoggerFactory.getLogger(ClickCounter.class);

	private final ConcurrentHashMap<String, Long> waiting = new ConcurrentHashMap<>();

	private final LinkRepository links;

	ClickCounter(LinkRepository links) {
		this.links = links;
	}

	void add(String code) {
		waiting.merge(code, 1L, Long::sum);
	}

	@Scheduled(fixedDelay = 1000)
	@PreDestroy
	synchronized void save() {
		Map<String, Long> batch = new HashMap<>();
		// remove() returns the final count, so a click added meanwhile starts a new one.
		waiting.keySet().forEach(code -> batch.put(code, waiting.remove(code)));
		if (batch.isEmpty()) {
			return;
		}
		try {
			links.addClicks(batch);
		}
		catch (DataAccessException | TransactionException ex) {
			batch.forEach((code, count) -> waiting.merge(code, count, Long::sum));
			log.warn("Could not save clicks for {} links, will try again: {}", batch.size(), ex.getMessage());
		}
	}

}
