package io.github.opendonationassistant.kick.subscription;

import io.micronaut.data.annotation.Query;
import io.micronaut.data.jdbc.annotation.JdbcRepository;
import io.micronaut.data.model.query.builder.sql.Dialect;
import io.micronaut.data.repository.CrudRepository;
import java.time.Instant;
import java.util.Optional;

@JdbcRepository(dialect = Dialect.POSTGRES)
public interface SubscribersDataRepository
  extends CrudRepository<SubscribersData, String> {
  Optional<SubscribersData> findByRecipientIdAndKickUserId(
    String recipientId,
    String kickUserId
  );

  @Query(
    value = "INSERT INTO subscribers (id, recipient_id, kick_user_id, username, " +
    "expires_at, updated_at) VALUES (:id, :recipientId, :kickUserId, " +
    ":username, :expiresAt, :updatedAt) " +
    "ON CONFLICT (id) DO UPDATE SET username = excluded.username, " +
    "expires_at = excluded.expires_at, updated_at = excluded.updated_at",
    nativeQuery = true
  )
  void upsert(
    String id,
    String recipientId,
    String kickUserId,
    String username,
    Instant expiresAt,
    Instant updatedAt
  );
}
