import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { API } from './config';
import {
  AppNotification, AuditEvent, OrgRole, Organization, Page, Project, ProjectMember, ProjectRole,
  ProjectStatus, Task, TaskPriority, TaskStatus, UserProfile,
} from './models';

// Builds query parameters, skipping empty values.
function params(values: Record<string, string | number | null | undefined>): HttpParams {
  let p = new HttpParams();
  for (const [key, value] of Object.entries(values)) {
    if (value !== null && value !== undefined && value !== '') {
      p = p.set(key, String(value));
    }
  }
  return p;
}

export interface PageQuery {
  page: number;
  size: number;
  search?: string;
  sortBy?: string;
  direction?: 'asc' | 'desc';
}

/** Every backend call the UI makes. All go to /api/** -> API Gateway. */
@Injectable({ providedIn: 'root' })
export class ApiService {
  private readonly http = inject(HttpClient);

  // ---- User Service: organizations ----

  organizations(): Observable<Organization[]> {
    return this.http.get<Organization[]>(`${API}/organizations`);
  }

  createOrganization(body: { name: string; description: string | null; creatorName: string }): Observable<Organization> {
    return this.http.post<Organization>(`${API}/organizations`, body);
  }

  updateOrganization(id: string, body: { name: string; description: string | null }): Observable<Organization> {
    return this.http.put<Organization>(`${API}/organizations/${id}`, body);
  }

  // ---- User Service: users ----

  organizationUsers(orgId: string, q: PageQuery): Observable<Page<UserProfile>> {
    return this.http.get<Page<UserProfile>>(`${API}/organizations/${orgId}/users`, {
      params: params({ page: q.page, size: q.size, search: q.search, sortBy: q.sortBy ?? 'name', direction: q.direction ?? 'asc' }),
    });
  }

  createUser(body: { name: string; email: string; authUserId: string; organizationId: string }): Observable<UserProfile> {
    return this.http.post<UserProfile>(`${API}/users`, body);
  }

  changeRoles(userId: string, roles: OrgRole[]): Observable<UserProfile> {
    return this.http.put<UserProfile>(`${API}/users/${userId}/roles`, { roles });
  }

  // ---- Project Service: projects ----

  projects(orgId: string, q: PageQuery & { status?: ProjectStatus | null }): Observable<Page<Project>> {
    return this.http.get<Page<Project>>(`${API}/projects`, {
      params: params({
        organizationId: orgId, status: q.status, search: q.search, page: q.page, size: q.size,
        sortBy: q.sortBy ?? 'createdAt', direction: q.direction ?? 'desc',
      }),
    });
  }

  project(id: string, orgId: string): Observable<Project> {
    return this.http.get<Project>(`${API}/projects/${id}`, { params: params({ organizationId: orgId }) });
  }

  createProject(body: { name: string; description: string | null; organizationId: string; startDate: string | null; dueDate: string | null }): Observable<Project> {
    return this.http.post<Project>(`${API}/projects`, body);
  }

  updateProjectStatus(id: string, orgId: string, status: ProjectStatus): Observable<Project> {
    return this.http.patch<Project>(`${API}/projects/${id}/status`, { status }, { params: params({ organizationId: orgId }) });
  }

  deleteProject(id: string, orgId: string): Observable<void> {
    return this.http.delete<void>(`${API}/projects/${id}`, { params: params({ organizationId: orgId }) });
  }

  // ---- Project Service: members ----

  members(projectId: string): Observable<ProjectMember[]> {
    return this.http.get<ProjectMember[]>(`${API}/projects/${projectId}/members`);
  }

  addMember(projectId: string, authUserId: string, role: ProjectRole): Observable<ProjectMember> {
    return this.http.post<ProjectMember>(`${API}/projects/${projectId}/members`, { authUserId, role });
  }

  changeMemberRole(projectId: string, userId: string, role: ProjectRole): Observable<ProjectMember> {
    return this.http.patch<ProjectMember>(`${API}/projects/${projectId}/members/${userId}`, { role });
  }

  removeMember(projectId: string, userId: string): Observable<void> {
    return this.http.delete<void>(`${API}/projects/${projectId}/members/${userId}`);
  }

  // ---- Project Service: tasks ----

  tasks(projectId: string, q: PageQuery & { status?: TaskStatus | null; priority?: TaskPriority | null }): Observable<Page<Task>> {
    return this.http.get<Page<Task>>(`${API}/tasks`, {
      params: params({
        projectId, status: q.status, priority: q.priority, search: q.search, page: q.page, size: q.size,
        sortBy: q.sortBy ?? 'createdAt', direction: q.direction ?? 'desc',
      }),
    });
  }

  createTask(body: { title: string; description: string | null; projectId: string; priority: TaskPriority; dueDate: string | null }): Observable<Task> {
    return this.http.post<Task>(`${API}/tasks`, body);
  }

  updateTaskStatus(taskId: string, projectId: string, status: TaskStatus): Observable<Task> {
    return this.http.patch<Task>(`${API}/tasks/${taskId}/status`, { status }, { params: params({ projectId }) });
  }

  assignTask(taskId: string, projectId: string, assigneeAuthUserId: string): Observable<Task> {
    return this.http.patch<Task>(`${API}/tasks/${taskId}/assignment`, { assigneeAuthUserId }, { params: params({ projectId }) });
  }

  deleteTask(taskId: string, projectId: string): Observable<void> {
    return this.http.delete<void>(`${API}/tasks/${taskId}`, { params: params({ projectId }) });
  }

  // ---- Notification Service ----

  notifications(page = 0, size = 10): Observable<Page<AppNotification>> {
    return this.http.get<Page<AppNotification>>(`${API}/notifications`, { params: params({ page, size }) });
  }

  auditEvents(q: { page: number; size: number; eventType?: string | null }): Observable<Page<AuditEvent>> {
    return this.http.get<Page<AuditEvent>>(`${API}/notifications/audit`, {
      params: params({ page: q.page, size: q.size, eventType: q.eventType }),
    });
  }
}
