package com.projectmanager.membership;

import java.util.*;

/** Implemented by M02/M03/M06. Both methods run under the caller's transaction and member locks. */
public interface HandoverParticipant {
  record Context(
      UUID actorId,
      UUID workspaceId,
      UUID projectId,
      UUID targetId,
      String changeType,
      String targetRole) {}

  record Responsibility(String id, String label, long version, boolean allowUnassigned) {}

  String module();

  List<Responsibility> previewHandover(Context context);

  /**
   * Must recheck successor qualifications; null is permitted only for explicitly unassigned
   * responsibilities.
   */
  void applyHandover(Context context, List<Responsibility> expected, Map<String, UUID> assignments);
}
