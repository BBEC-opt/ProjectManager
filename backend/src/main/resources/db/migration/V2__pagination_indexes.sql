CREATE INDEX change_page ON membership_change(workspace_id,id);
CREATE INDEX audit_workspace_page ON audit_log(workspace_id,created_at DESC,id DESC) WHERE project_id IS NULL;
CREATE INDEX audit_project_page ON audit_log(project_id,created_at DESC,id DESC) WHERE project_id IS NOT NULL;
