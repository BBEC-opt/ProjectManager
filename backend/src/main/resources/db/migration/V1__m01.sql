CREATE TABLE account (
 id uuid PRIMARY KEY, email varchar(255) NOT NULL UNIQUE, password_hash varchar(255) NOT NULL,
 status varchar(255) NOT NULL CHECK (status IN ('ACTIVE','DISABLED')),
 version bigint NOT NULL, created_at timestamptz NOT NULL, updated_at timestamptz NOT NULL
);
CREATE TABLE workspace (
 id uuid PRIMARY KEY, name varchar(255) NOT NULL,
 version bigint NOT NULL, created_at timestamptz NOT NULL, updated_at timestamptz NOT NULL
);
CREATE TABLE workspace_member (
 id uuid PRIMARY KEY, workspace_id uuid NOT NULL REFERENCES workspace(id), account_id uuid NOT NULL REFERENCES account(id),
 role varchar(255) NOT NULL CHECK (role IN ('ADMIN','MEMBER')), status varchar(255) NOT NULL CHECK (status IN ('ACTIVE','REMOVED')),
 version bigint NOT NULL, created_at timestamptz NOT NULL, updated_at timestamptz NOT NULL,
 UNIQUE (workspace_id, account_id)
);
CREATE TABLE workspace_invitation (
 id uuid PRIMARY KEY, workspace_id uuid NOT NULL REFERENCES workspace(id), email varchar(255) NOT NULL,
 token_hash varchar(255) NOT NULL UNIQUE, expires_at timestamptz NOT NULL, invited_by uuid NOT NULL REFERENCES account(id),
 status varchar(255) NOT NULL CHECK (status IN ('PENDING','ACCEPTED','REVOKED','EXPIRED')),
 version bigint NOT NULL, created_at timestamptz NOT NULL, updated_at timestamptz NOT NULL
);
CREATE TABLE project (
 id uuid PRIMARY KEY, workspace_id uuid NOT NULL REFERENCES workspace(id), name varchar(255) NOT NULL,
 background text, goal text NOT NULL, scope text, owner_id uuid NOT NULL, start_date date, end_date date,
 timezone varchar(255) NOT NULL, status varchar(255) NOT NULL CHECK (status IN ('ACTIVE','ARCHIVED')),
 lifecycle_version bigint NOT NULL DEFAULT 0,
 version bigint NOT NULL, created_at timestamptz NOT NULL, updated_at timestamptz NOT NULL,
 UNIQUE (workspace_id,id), FOREIGN KEY (workspace_id,owner_id) REFERENCES workspace_member(workspace_id,account_id),
 CHECK (end_date IS NULL OR start_date IS NULL OR end_date >= start_date)
);
CREATE TABLE project_member (
 id uuid PRIMARY KEY, workspace_id uuid NOT NULL, project_id uuid NOT NULL, account_id uuid NOT NULL,
 role varchar(255) NOT NULL CHECK (role IN ('MANAGER','CONTRIBUTOR','VIEWER')),
 status varchar(255) NOT NULL CHECK (status IN ('ACTIVE','REMOVED')),
 version bigint NOT NULL, created_at timestamptz NOT NULL, updated_at timestamptz NOT NULL,
 UNIQUE(project_id,account_id),
 FOREIGN KEY(workspace_id,project_id) REFERENCES project(workspace_id,id),
 FOREIGN KEY(workspace_id,account_id) REFERENCES workspace_member(workspace_id,account_id)
);
ALTER TABLE project ADD CONSTRAINT project_owner_membership FOREIGN KEY(id,owner_id)
 REFERENCES project_member(project_id,account_id) DEFERRABLE INITIALLY DEFERRED;
CREATE TABLE milestone (
 id uuid PRIMARY KEY, workspace_id uuid NOT NULL, project_id uuid NOT NULL, title varchar(255) NOT NULL,
 goal text, due_date date, completion_criteria text NOT NULL CHECK(length(trim(completion_criteria)) > 0),
 status varchar(255) NOT NULL CHECK(status IN ('PLANNED','COMPLETED')), completed_at timestamptz, completion_note text,
 version bigint NOT NULL, created_at timestamptz NOT NULL, updated_at timestamptz NOT NULL,
 FOREIGN KEY(workspace_id,project_id) REFERENCES project(workspace_id,id),
 CHECK ((status = 'PLANNED' AND completed_at IS NULL) OR (status = 'COMPLETED' AND completed_at IS NOT NULL AND completion_note IS NOT NULL))
);
CREATE TABLE membership_change (
 id uuid PRIMARY KEY, workspace_id uuid NOT NULL REFERENCES workspace(id), project_id uuid,
 target_id uuid NOT NULL REFERENCES account(id), requested_by uuid NOT NULL REFERENCES account(id),
 change_type varchar(255) NOT NULL CHECK(change_type IN ('REMOVE','DOWNGRADE')), target_role varchar(255),
 status varchar(255) NOT NULL CHECK(status IN ('PENDING','CONFIRMED')), plan text NOT NULL,
 version bigint NOT NULL, created_at timestamptz NOT NULL, updated_at timestamptz NOT NULL,
 FOREIGN KEY(workspace_id,project_id) REFERENCES project(workspace_id,id)
);
CREATE TABLE audit_log (
 id uuid PRIMARY KEY, actor_id uuid NOT NULL, workspace_id uuid, project_id uuid,
 action varchar(255) NOT NULL, reason text, payload text NOT NULL,
 version bigint NOT NULL, created_at timestamptz NOT NULL, updated_at timestamptz NOT NULL
);
CREATE TABLE outbox_event (
 id uuid PRIMARY KEY, actor_id uuid NOT NULL, workspace_id uuid, project_id uuid,
 action varchar(255) NOT NULL, payload text NOT NULL, aggregate_version bigint NOT NULL,
 published_at timestamptz, attempts integer NOT NULL DEFAULT 0, next_attempt_at timestamptz NOT NULL,
 version bigint NOT NULL, created_at timestamptz NOT NULL, updated_at timestamptz NOT NULL
);
CREATE TABLE event_delivery (
 id uuid PRIMARY KEY, event_id uuid NOT NULL REFERENCES outbox_event(id), consumer_name varchar(255) NOT NULL,
 version bigint NOT NULL, created_at timestamptz NOT NULL, updated_at timestamptz NOT NULL,
 UNIQUE(event_id,consumer_name)
);
CREATE TABLE idempotency_record (
 id uuid PRIMARY KEY, actor_id uuid NOT NULL REFERENCES account(id), request_key varchar(255) NOT NULL,
 scope text NOT NULL, request_hash varchar(255) NOT NULL, response text NOT NULL, expires_at timestamptz NOT NULL,
 version bigint NOT NULL, created_at timestamptz NOT NULL, updated_at timestamptz NOT NULL,
 UNIQUE(actor_id,scope,request_key)
);
CREATE INDEX project_list ON project(workspace_id,status,id);
CREATE INDEX project_member_account ON project_member(account_id,status,project_id);
CREATE INDEX milestone_list ON milestone(project_id,due_date,id);
CREATE INDEX invitation_workspace ON workspace_invitation(workspace_id,id);
CREATE INDEX outbox_pending ON outbox_event(next_attempt_at) WHERE published_at IS NULL;
CREATE INDEX change_workspace ON membership_change(workspace_id,status,id);
CREATE INDEX audit_scope ON audit_log(workspace_id,project_id,created_at);
