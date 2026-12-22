package com.projectmanager.common;

import java.util.UUID;

/**
 * Register as a bean. Consumers must reauthorize recipients and deduplicate external effects by
 * eventId.
 */
public interface OutboxConsumer {
  String name();

  void accept(UUID eventId, String payload);
}
