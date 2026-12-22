package com.projectmanager.workspace;

import com.projectmanager.common.BaseEntity;
import jakarta.persistence.*;

@Entity
@Table(name = "workspace")
public class Workspace extends BaseEntity {
  public String name;
}
