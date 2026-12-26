package dev.shortener.link;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
class LinkRepository {

	private final JdbcClient jdbc;

	private final JdbcTemplate batches;

	LinkRepository(JdbcClient jdbc, JdbcTemplate batches) {
		this.jdbc = jdbc;
		this.batches = batches;
	}

	/**
	 * Empty if the code is taken. The primary key decides, not a check beforehand, so two
	 * people asking for the same alias at once cannot both get it.
	 */
	Optional<Link> insert(String code, String url, Instant expiresAt) {
		return jdbc
			.sql("insert into links (code, url, expires_at) values (?, ?, ?) on conflict do nothing returning *")
			.params(code, url, expiresAt == null ? null : Timestamp.from(expiresAt))
			.query(LinkRepository::link)
			.optional();
	}

	Optional<Link> find(String code) {
		return jdbc.sql("select * from links where code = ?").param(code).query(LinkRepository::link).optional();
	}

	@Transactional
	public void addClicks(Map<String, Long> clicks) {
		// Sorted, so two instances saving the same links lock the rows in the same order.
		// Different orders could leave each waiting for the other.
		var sorted = new TreeMap<>(clicks);
		batches.batchUpdate("update links set clicks = clicks + ? where code = ?", sorted.entrySet(), 500,
				(statement, entry) -> {
					statement.setLong(1, entry.getValue());
					statement.setString(2, entry.getKey());
				});
	}

	private static Link link(ResultSet row, int number) throws SQLException {
		Timestamp expiresAt = row.getTimestamp("expires_at");
		return new Link(row.getString("code"), row.getString("url"), row.getTimestamp("created_at").toInstant(),
				expiresAt == null ? null : expiresAt.toInstant(), row.getLong("clicks"));
	}

}
