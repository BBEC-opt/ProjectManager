package com.projectmanager.common;

import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name = "event_delivery")
public class EventDelivery extends BaseEntity {
  public UUID eventId;
  public String consumerName;
}
