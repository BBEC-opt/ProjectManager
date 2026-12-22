package com.projectmanager.common;

import java.time.Instant;
import java.util.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class OutboxDispatcher {
  private final Store db;
  private final List<OutboxConsumer> consumers;
  private final TransactionTemplate tx;

  public OutboxDispatcher(Store db, List<OutboxConsumer> consumers, TransactionTemplate tx) {
    this.db = db;
    this.consumers = consumers;
    this.tx = tx;
  }

  @Scheduled(fixedDelayString = "${app.outbox-delay-ms:5000}")
  public void dispatch() {
    // No downstream modules are installed in M01: retain events for later consumers.
    if (consumers.isEmpty()) return;
    for (int i = 0; i < 50; i++) {
      UUID id =
          tx.execute(
              s -> {
                var rows =
                    db.em()
                        .createNativeQuery(
                            "select id from outbox_event where published_at is null and"
                                + " next_attempt_at <= now() order by created_at limit 1 for update"
                                + " skip locked",
                            UUID.class)
                        .getResultList();
                if (rows.isEmpty()) return null;
                UUID value = (UUID) rows.get(0);
                var event = db.get(OutboxEvent.class, value);
                event.nextAttemptAt = Instant.now().plusSeconds(60);
                return value;
              });
      if (id == null) return;
      try {
        for (var consumer : consumers)
          tx.executeWithoutResult(
              s -> {
                var event = db.lock(OutboxEvent.class, id);
                if (db.one(
                        EventDelivery.class,
                        "select d from EventDelivery d where d.eventId=:e and d.consumerName=:c",
                        "e",
                        id,
                        "c",
                        consumer.name())
                    .isEmpty()) {
                  consumer.accept(id, event.payload);
                  EventDelivery delivery = new EventDelivery();
                  delivery.eventId = id;
                  delivery.consumerName = consumer.name();
                  db.add(delivery);
                }
              });
        tx.executeWithoutResult(s -> db.lock(OutboxEvent.class, id).publishedAt = Instant.now());
      } catch (Exception e) {
        tx.executeWithoutResult(
            s -> {
              var event = db.lock(OutboxEvent.class, id);
              event.attempts++;
              event.nextAttemptAt =
                  Instant.now().plusSeconds(Math.min(3600, 1L << Math.min(event.attempts, 12)));
            });
      }
    }
  }
}
