package com.projectmanager.identity;

import com.projectmanager.common.BaseEntity;
import jakarta.persistence.*;

@Entity
@Table(name = "account")
public class Account extends BaseEntity {
  public String email;
  public String passwordHash;
  public String status;
}
