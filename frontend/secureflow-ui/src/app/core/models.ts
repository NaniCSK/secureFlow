// Shapes of the backend responses (see docs/*.md for the APIs).

export type OrgRole = 'SUPER_ADMIN' | 'ORG_ADMIN' | 'MANAGER' | 'MEMBER' | 'VIEWER';
export const ORG_ROLES: OrgRole[] = ['SUPER_ADMIN', 'ORG_ADMIN', 'MANAGER', 'MEMBER', 'VIEWER'];

export type ProjectStatus = 'PLANNING' | 'ACTIVE' | 'ON_HOLD' | 'COMPLETED' | 'CANCELLED';
export const PROJECT_STATUSES: ProjectStatus[] = ['PLANNING', 'ACTIVE', 'ON_HOLD', 'COMPLETED', 'CANCELLED'];

export type TaskStatus = 'TODO' | 'IN_PROGRESS' | 'IN_REVIEW' | 'BLOCKED' | 'COMPLETED' | 'CANCELLED';
export const TASK_STATUSES: TaskStatus[] = ['TODO', 'IN_PROGRESS', 'IN_REVIEW', 'BLOCKED', 'COMPLETED', 'CANCELLED'];

export type TaskPriority = 'LOW' | 'MEDIUM' | 'HIGH' | 'URGENT';
export const TASK_PRIORITIES: TaskPriority[] = ['LOW', 'MEDIUM', 'HIGH', 'URGENT'];

export type ProjectRole = 'PROJECT_ADMIN' | 'EDITOR' | 'VIEWER';
export const PROJECT_ROLES: ProjectRole[] = ['PROJECT_ADMIN', 'EDITOR', 'VIEWER'];

export interface Page<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  last: boolean;
}

export interface LoginResponse {
  accessToken: string;
  refreshToken: string;
  tokenType: string;
  message: string;
}

export interface UserProfile {
  id: string;            // User Service profile ID
  authUserId: string;    // Auth Service ID (JWT subject)
  name: string;
  email: string;
  organizationId: string | null;
  organizationName: string | null;
  roles: OrgRole[];
  active: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface Organization {
  id: string;
  name: string;
  description: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface Project {
  id: string;
  name: string;
  description: string | null;
  organizationId: string;
  ownerId: string;
  status: ProjectStatus;
  startDate: string | null;
  dueDate: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface Task {
  id: string;
  title: string;
  description: string | null;
  projectId: string;
  assignedTo: string | null;   // profile ID
  createdBy: string;
  status: TaskStatus;
  priority: TaskPriority;
  dueDate: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface ProjectMember {
  id: string;
  projectId: string;
  userId: string;              // profile ID
  role: ProjectRole;
  owner: boolean;
  joinedAt: string;
}

export interface AppNotification {
  id: string;
  type: string;
  message: string;
  eventId: string;
  createdAt: string;
}

export interface AuditEvent {
  eventId: string;
  eventType: string;
  eventVersion: number;
  sourceTopic: string;
  organizationId: string | null;
  actorUserId: string | null;
  occurredAt: string | null;
  payload: string | null;
  receivedAt: string;
}

// The common error body of every SecureFlow service and the gateway.
export interface ApiError {
  status: number;
  error: string;
  message: string;
  fieldErrors?: Record<string, string>;
}
