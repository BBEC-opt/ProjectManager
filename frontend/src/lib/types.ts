export type Account = { id: string; email: string };
export type Workspace = {
  id: string;
  name: string;
  role: string;
  version: number;
};
export type Project = {
  id: string;
  workspaceId: string;
  name: string;
  background: string | null;
  goal: string;
  scope: string | null;
  ownerId: string;
  startDate: string | null;
  endDate: string | null;
  timezone: string;
  status: string;
  lifecycleVersion: number;
  version: number;
  role: string;
};
export type Member = {
  id: string;
  accountId: string;
  email: string;
  role: string;
  status: string;
  version: number;
};
export type Milestone = {
  id: string;
  title: string;
  goal: string | null;
  dueDate: string | null;
  completionCriteria: string;
  status: string;
  completedAt: string | null;
  completionNote: string | null;
  version: number;
};
export type Invitation = {
  id: string;
  email: string;
  status: string;
  expiresAt: string;
  version: number;
};
export type Change = {
  id: string;
  workspaceId: string;
  projectId: string | null;
  targetId: string;
  changeType: string;
  targetRole: string | null;
  status: string;
  version: number;
  projects?: { projectId: string; approved: boolean }[];
  plan?: {
    ownerId: string;
    newOwnerId?: string;
    approved: boolean;
    responsibilities: Record<
      string,
      { id: string; label: string; version: number; allowUnassigned: boolean }[]
    >;
    assignments: Record<string, string | null>;
  };
};
export type Audit = {
  id: string;
  actorId: string;
  action: string;
  reason: string | null;
  payload: string;
  createdAt: string;
};
