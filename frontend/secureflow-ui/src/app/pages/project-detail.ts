import { DatePipe } from '@angular/common';
import { Component, DestroyRef, OnInit, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, FormControl, FormGroupDirective, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { debounceTime, distinctUntilChanged, firstValueFrom } from 'rxjs';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatDatepickerModule } from '@angular/material/datepicker';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatSelectModule } from '@angular/material/select';
import { MatSnackBar, MatSnackBarModule } from '@angular/material/snack-bar';
import { MatTableModule } from '@angular/material/table';
import { MatTabsModule } from '@angular/material/tabs';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errorMessage } from '../core/errors';
import {
  PROJECT_ROLES, PROJECT_STATUSES, Project, ProjectMember, ProjectRole, ProjectStatus,
  TASK_PRIORITIES, TASK_STATUSES, Task, TaskPriority, TaskStatus, UserProfile,
} from '../core/models';
import { PageState } from '../shared/page-state';
import { label, shortId, toInstant } from '../shared/format';

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * One project: its tasks and members.
 *
 * IDs: tasks and members store User Service *profile* IDs, but the add-member and assign APIs
 * take *Auth* IDs. The organization user directory has both, so we use it when we can read it
 * (ORG_ADMIN / MANAGER / VIEWER). Plain MEMBERs get 403 there and type the Auth ID instead.
 */
@Component({
  selector: 'app-project-detail',
  imports: [
    DatePipe, RouterLink, ReactiveFormsModule, MatTabsModule, MatTableModule, MatPaginatorModule, MatFormFieldModule,
    MatInputModule, MatSelectModule, MatButtonModule, MatIconModule, MatCardModule, MatDatepickerModule,
    MatSnackBarModule, PageState,
  ],
  styles: `
    .meta { display: flex; gap: 24px; flex-wrap: wrap; margin-bottom: 16px; }
    .inline-select { width: 160px; }
    td .mat-mdc-form-field { margin: 4px 0; }
    .tab-body { padding: 16px 0; }
    .card-gap { margin-bottom: 16px; }
    .wide-fields > mat-form-field { min-width: 220px; }
  `,
  template: `
    <a mat-button routerLink="/projects"><mat-icon>arrow_back</mat-icon> Projects</a>

    <app-page-state [loading]="loading()" [error]="error()" [empty]="false" (retry)="load()">
      @if (project(); as p) {
        <div class="page-header">
          <h1>{{ p.name }}</h1>
          <div class="filters">
            @if (canEdit()) {
              <mat-form-field appearance="outline" subscriptSizing="dynamic">
                <mat-label>Status</mat-label>
                <mat-select [value]="p.status" (selectionChange)="changeProjectStatus($event.value)">
                  @for (s of projectStatuses; track s) { <mat-option [value]="s">{{ label(s) }}</mat-option> }
                </mat-select>
              </mat-form-field>
            } @else {
              <span class="badge">{{ label(p.status) }}</span>
            }
            @if (canManage()) {
              <button mat-stroked-button color="warn" (click)="deleteProject()"><mat-icon>delete</mat-icon> Delete</button>
            }
          </div>
        </div>
        @if (p.description) { <p>{{ p.description }}</p> }
        <div class="meta muted">
          <span>Start: {{ (p.startDate | date: 'mediumDate') || '—' }}</span>
          <span>Due: {{ (p.dueDate | date: 'mediumDate') || '—' }}</span>
          <span>Your access: {{ accessLabel() }}</span>
        </div>

        <mat-tab-group>
          <!-- ===================== Tasks ===================== -->
          <mat-tab label="Tasks">
            <div class="tab-body">
              @if (canEdit()) {
                <mat-card class="card-gap">
                  <mat-card-content>
                    @if (taskFormError()) { <p class="form-error" role="alert">{{ taskFormError() }}</p> }
                    <form [formGroup]="taskForm" #taskFormDir="ngForm" (ngSubmit)="createTask(taskFormDir)" class="row wide-fields">
                      <mat-form-field appearance="outline">
                        <mat-label>New task title</mat-label>
                        <input matInput formControlName="title" />
                        @if (taskForm.controls.title.hasError('required')) { <mat-error>Title is required</mat-error> }
                        @if (taskForm.controls.title.hasError('maxlength')) { <mat-error>Too long</mat-error> }
                      </mat-form-field>
                      <mat-form-field appearance="outline">
                        <mat-label>Priority</mat-label>
                        <mat-select formControlName="priority">
                          @for (pr of priorities; track pr) { <mat-option [value]="pr">{{ label(pr) }}</mat-option> }
                        </mat-select>
                      </mat-form-field>
                      <mat-form-field appearance="outline">
                        <mat-label>Due date</mat-label>
                        <input matInput [matDatepicker]="taskDue" formControlName="dueDate" />
                        <mat-datepicker-toggle matIconSuffix [for]="taskDue" />
                        <mat-datepicker #taskDue />
                      </mat-form-field>
                      <mat-form-field appearance="outline" style="flex:2">
                        <mat-label>Description</mat-label>
                        <input matInput formControlName="description" />
                      </mat-form-field>
                      <div style="flex:0"><button mat-flat-button color="primary" type="submit" [disabled]="saving()">Add task</button></div>
                    </form>
                  </mat-card-content>
                </mat-card>
              }

              <div class="filters">
                <mat-form-field appearance="outline">
                  <mat-label>Search tasks</mat-label>
                  <input matInput [formControl]="taskSearch" />
                  <mat-icon matSuffix>search</mat-icon>
                </mat-form-field>
                <mat-form-field appearance="outline">
                  <mat-label>Status</mat-label>
                  <mat-select [formControl]="taskStatusFilter">
                    <mat-option [value]="null">All</mat-option>
                    @for (s of taskStatuses; track s) { <mat-option [value]="s">{{ label(s) }}</mat-option> }
                  </mat-select>
                </mat-form-field>
                <mat-form-field appearance="outline">
                  <mat-label>Priority</mat-label>
                  <mat-select [formControl]="taskPriorityFilter">
                    <mat-option [value]="null">All</mat-option>
                    @for (pr of priorities; track pr) { <mat-option [value]="pr">{{ label(pr) }}</mat-option> }
                  </mat-select>
                </mat-form-field>
              </div>

              <mat-card class="table-card">
                <app-page-state [loading]="tasksLoading()" [error]="tasksError()" [empty]="tasks().length === 0"
                                emptyText="No tasks" emptyIcon="task_alt" (retry)="loadTasks()">
                  <table mat-table [dataSource]="tasks()">
                    <ng-container matColumnDef="title">
                      <th mat-header-cell *matHeaderCellDef>Title</th>
                      <td mat-cell *matCellDef="let t">
                        <div>{{ t.title }}</div>
                        @if (t.description) { <div class="muted">{{ t.description }}</div> }
                      </td>
                    </ng-container>
                    <ng-container matColumnDef="priority">
                      <th mat-header-cell *matHeaderCellDef>Priority</th>
                      <td mat-cell *matCellDef="let t">
                        <span class="badge" [class.bad]="t.priority === 'URGENT'" [class.warn]="t.priority === 'HIGH'">{{ label(t.priority) }}</span>
                      </td>
                    </ng-container>
                    <ng-container matColumnDef="status">
                      <th mat-header-cell *matHeaderCellDef>Status</th>
                      <td mat-cell *matCellDef="let t">
                        @if (canEdit()) {
                          <mat-form-field appearance="outline" subscriptSizing="dynamic" class="inline-select">
                            <mat-select [value]="t.status" (selectionChange)="changeTaskStatus(t, $event.value)" aria-label="Task status">
                              @for (s of taskStatuses; track s) { <mat-option [value]="s">{{ label(s) }}</mat-option> }
                            </mat-select>
                          </mat-form-field>
                        } @else { {{ label(t.status) }} }
                      </td>
                    </ng-container>
                    <ng-container matColumnDef="assignee">
                      <th mat-header-cell *matHeaderCellDef>Assignee</th>
                      <td mat-cell *matCellDef="let t">
                        @if (canEdit() && directory()) {
                          <mat-form-field appearance="outline" subscriptSizing="dynamic" class="inline-select">
                            <mat-select [value]="t.assignedTo" (selectionChange)="assign(t, $event.value)" placeholder="Unassigned" aria-label="Assignee">
                              @for (m of assignable(); track m.id) { <mat-option [value]="m.id">{{ m.name }}</mat-option> }
                            </mat-select>
                          </mat-form-field>
                        } @else {
                          {{ personName(t.assignedTo) || 'Unassigned' }}
                        }
                      </td>
                    </ng-container>
                    <ng-container matColumnDef="dueDate">
                      <th mat-header-cell *matHeaderCellDef>Due</th>
                      <td mat-cell *matCellDef="let t">{{ t.dueDate | date: 'mediumDate' }}</td>
                    </ng-container>
                    <ng-container matColumnDef="actions">
                      <th mat-header-cell *matHeaderCellDef></th>
                      <td mat-cell *matCellDef="let t">
                        @if (canEdit()) {
                          <button mat-icon-button (click)="deleteTask(t)" aria-label="Delete task"><mat-icon>delete</mat-icon></button>
                        }
                      </td>
                    </ng-container>
                    <tr mat-header-row *matHeaderRowDef="taskColumns"></tr>
                    <tr mat-row *matRowDef="let t; columns: taskColumns"></tr>
                  </table>
                </app-page-state>
                <mat-paginator [length]="taskTotal()" [pageIndex]="taskPage()" [pageSize]="taskSize()"
                               [pageSizeOptions]="[5, 10, 25, 50]" (page)="onTaskPage($event)" />
              </mat-card>

              @if (canEdit() && !directory()) {
                <mat-card style="margin-top:16px">
                  <mat-card-content>
                    <h3>Assign a task by account ID</h3>
                    <p class="muted">You can't read the organization directory, so enter the assignee's account (Auth) ID.</p>
                    <form [formGroup]="assignForm" #assignFormDir="ngForm" (ngSubmit)="assignByAuthId(assignFormDir)" class="row wide-fields">
                      <mat-form-field appearance="outline">
                        <mat-label>Task</mat-label>
                        <mat-select formControlName="taskId">
                          @for (t of tasks(); track t.id) { <mat-option [value]="t.id">{{ t.title }}</mat-option> }
                        </mat-select>
                      </mat-form-field>
                      <mat-form-field appearance="outline">
                        <mat-label>Assignee account ID</mat-label>
                        <input matInput formControlName="authUserId" />
                        @if (assignForm.controls.authUserId.hasError('pattern')) { <mat-error>Not a valid ID</mat-error> }
                      </mat-form-field>
                      <div style="flex:0"><button mat-stroked-button type="submit" [disabled]="saving()">Assign</button></div>
                    </form>
                  </mat-card-content>
                </mat-card>
              }
            </div>
          </mat-tab>

          <!-- ===================== Members ===================== -->
          <mat-tab label="Members ({{ members().length }})">
            <div class="tab-body">
              @if (canManage()) {
                <mat-card class="card-gap">
                  <mat-card-content>
                    @if (memberFormError()) { <p class="form-error" role="alert">{{ memberFormError() }}</p> }
                    <form [formGroup]="memberForm" #memberFormDir="ngForm" (ngSubmit)="addMember(memberFormDir)" class="row wide-fields">
                      @if (directory()) {
                        <mat-form-field appearance="outline">
                          <mat-label>Person</mat-label>
                          <mat-select formControlName="authUserId">
                            @for (u of nonMembers(); track u.id) { <mat-option [value]="u.authUserId">{{ u.name }} ({{ u.email }})</mat-option> }
                          </mat-select>
                          @if (memberForm.controls.authUserId.hasError('required')) { <mat-error>Choose a person</mat-error> }
                        </mat-form-field>
                      } @else {
                        <mat-form-field appearance="outline">
                          <mat-label>Account (Auth) ID</mat-label>
                          <input matInput formControlName="authUserId" />
                          @if (memberForm.controls.authUserId.hasError('required')) { <mat-error>Required</mat-error> }
                          @if (memberForm.controls.authUserId.hasError('pattern')) { <mat-error>Not a valid ID</mat-error> }
                        </mat-form-field>
                      }
                      <mat-form-field appearance="outline">
                        <mat-label>Project role</mat-label>
                        <mat-select formControlName="role">
                          @for (r of projectRoles; track r) { <mat-option [value]="r">{{ label(r) }}</mat-option> }
                        </mat-select>
                      </mat-form-field>
                      <div style="flex:0"><button mat-flat-button color="primary" type="submit" [disabled]="saving()">Add member</button></div>
                    </form>
                  </mat-card-content>
                </mat-card>
              }

              <mat-card class="table-card">
                <app-page-state [loading]="false" [error]="membersError()" [empty]="members().length === 0"
                                emptyText="No members yet" emptyIcon="group" (retry)="loadMembers()">
                  <table mat-table [dataSource]="members()">
                    <ng-container matColumnDef="person">
                      <th mat-header-cell *matHeaderCellDef>Person</th>
                      <td mat-cell *matCellDef="let m">
                        {{ personName(m.userId) }}
                        @if (m.owner) { <span class="badge ok">Owner</span> }
                      </td>
                    </ng-container>
                    <ng-container matColumnDef="role">
                      <th mat-header-cell *matHeaderCellDef>Role</th>
                      <td mat-cell *matCellDef="let m">
                        @if (canManage() && !m.owner) {
                          <mat-form-field appearance="outline" subscriptSizing="dynamic" class="inline-select">
                            <mat-select [value]="m.role" (selectionChange)="changeMemberRole(m, $event.value)" aria-label="Project role">
                              @for (r of projectRoles; track r) { <mat-option [value]="r">{{ label(r) }}</mat-option> }
                            </mat-select>
                          </mat-form-field>
                        } @else { {{ label(m.role) }} }
                      </td>
                    </ng-container>
                    <ng-container matColumnDef="joinedAt">
                      <th mat-header-cell *matHeaderCellDef>Joined</th>
                      <td mat-cell *matCellDef="let m">{{ m.joinedAt | date: 'mediumDate' }}</td>
                    </ng-container>
                    <ng-container matColumnDef="actions">
                      <th mat-header-cell *matHeaderCellDef></th>
                      <td mat-cell *matCellDef="let m">
                        @if (canManage() && !m.owner) {
                          <button mat-icon-button (click)="removeMember(m)" aria-label="Remove member"><mat-icon>person_remove</mat-icon></button>
                        }
                      </td>
                    </ng-container>
                    <tr mat-header-row *matHeaderRowDef="memberColumns"></tr>
                    <tr mat-row *matRowDef="let m; columns: memberColumns"></tr>
                  </table>
                </app-page-state>
              </mat-card>
            </div>
          </mat-tab>
        </mat-tab-group>
      }
    </app-page-state>
  `,
})
export class ProjectDetail implements OnInit {
  /** Route parameter :id (withComponentInputBinding). */
  readonly id = input.required<string>();

  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly snack = inject(MatSnackBar);
  private readonly destroyRef = inject(DestroyRef);
  private readonly fb = inject(FormBuilder);

  protected readonly label = label;
  protected readonly projectStatuses = PROJECT_STATUSES;
  protected readonly taskStatuses = TASK_STATUSES;
  protected readonly priorities = TASK_PRIORITIES;
  protected readonly projectRoles = PROJECT_ROLES;
  protected readonly taskColumns = ['title', 'priority', 'status', 'assignee', 'dueDate', 'actions'];
  protected readonly memberColumns = ['person', 'role', 'joinedAt', 'actions'];

  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly saving = signal(false);
  protected readonly project = signal<Project | null>(null);
  protected readonly members = signal<ProjectMember[]>([]);
  protected readonly membersError = signal<string | null>(null);
  /** Organization users, or null when the caller may not list them. */
  protected readonly directory = signal<UserProfile[] | null>(null);

  protected readonly tasks = signal<Task[]>([]);
  protected readonly tasksLoading = signal(true);
  protected readonly tasksError = signal<string | null>(null);
  protected readonly taskTotal = signal(0);
  protected readonly taskPage = signal(0);
  protected readonly taskSize = signal(10);
  protected readonly taskSearch = new FormControl('', { nonNullable: true });
  protected readonly taskStatusFilter = new FormControl<TaskStatus | null>(null);
  protected readonly taskPriorityFilter = new FormControl<TaskPriority | null>(null);

  protected readonly taskFormError = signal<string | null>(null);
  protected readonly taskForm = this.fb.group({
    title: ['', [Validators.required, Validators.maxLength(200)]],
    description: ['', Validators.maxLength(2000)],
    priority: ['MEDIUM' as TaskPriority, Validators.required],
    dueDate: [null as Date | null],
  });
  protected readonly assignForm = this.fb.nonNullable.group({
    taskId: ['', Validators.required],
    authUserId: ['', [Validators.required, Validators.pattern(UUID_PATTERN)]],
  });
  protected readonly memberFormError = signal<string | null>(null);
  protected readonly memberForm = this.fb.nonNullable.group({
    authUserId: ['', [Validators.required, Validators.pattern(UUID_PATTERN)]],
    role: ['EDITOR' as ProjectRole, Validators.required],
  });

  // ---- what the current user may do (mirrors ProjectAuthorizationService; the backend still decides) ----

  private readonly myProfileId = computed(() => this.auth.profile()?.id ?? null);
  private readonly myMembership = computed(() => this.members().find(m => m.userId === this.myProfileId()) ?? null);
  private readonly isOwner = computed(() => this.project()?.ownerId === this.myProfileId());
  protected readonly canEdit = computed(() =>
    this.isOwner() || this.myMembership()?.role === 'PROJECT_ADMIN' || this.myMembership()?.role === 'EDITOR');
  protected readonly canManage = computed(() => this.isOwner() || this.myMembership()?.role === 'PROJECT_ADMIN');
  protected readonly accessLabel = computed(() => {
    if (this.isOwner()) return 'Owner';
    const m = this.myMembership();
    if (m) return label(m.role);
    return this.auth.hasAnyRole('ORG_ADMIN', 'SUPER_ADMIN') ? 'Organization admin (read-only)' : 'Read-only';
  });

  private readonly peopleById = computed(() => new Map((this.directory() ?? []).map(u => [u.id, u])));
  /** Members (and the owner) in the directory: the only people a task can be assigned to. */
  protected readonly assignable = computed(() => {
    const ids = new Set(this.members().map(m => m.userId));
    const ownerId = this.project()?.ownerId;
    if (ownerId) ids.add(ownerId);
    return (this.directory() ?? []).filter(u => ids.has(u.id) && u.active);
  });
  protected readonly nonMembers = computed(() => {
    const ids = new Set(this.members().map(m => m.userId));
    return (this.directory() ?? []).filter(u => !ids.has(u.id) && u.active);
  });

  protected personName(profileId: string | null): string {
    if (!profileId) return '';
    if (profileId === this.myProfileId()) return 'You';
    return this.peopleById().get(profileId)?.name ?? `User ${shortId(profileId)}`;
  }

  private get orgId(): string {
    return this.auth.profile()?.organizationId ?? '';
  }

  ngOnInit(): void {
    const reload = () => { this.taskPage.set(0); void this.loadTasks(); };
    this.taskSearch.valueChanges.pipe(debounceTime(300), distinctUntilChanged(), takeUntilDestroyed(this.destroyRef)).subscribe(reload);
    this.taskStatusFilter.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(reload);
    this.taskPriorityFilter.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(reload);
    void this.load();
  }

  async load(): Promise<void> {
    this.loading.set(true);
    this.error.set(null);
    try {
      this.project.set(await firstValueFrom(this.api.project(this.id(), this.orgId)));
    } catch (err) {
      this.error.set(errorMessage(err));
      this.loading.set(false);
      return;
    }
    this.loading.set(false);
    await Promise.all([this.loadMembers(), this.loadDirectory(), this.loadTasks()]);
    this.syncMemberFormValidators();
  }

  async loadMembers(): Promise<void> {
    this.membersError.set(null);
    try {
      this.members.set(await firstValueFrom(this.api.members(this.id())));
    } catch (err) {
      this.membersError.set(errorMessage(err));
    }
  }

  private async loadDirectory(): Promise<void> {
    try {
      const page = await firstValueFrom(this.api.organizationUsers(this.orgId, { page: 0, size: 100 }));
      this.directory.set(page.content);
    } catch {
      this.directory.set(null);   // 403 for plain members: fall back to typing IDs
    }
  }

  /** With the directory the field is a select, so the UUID text pattern isn't needed. */
  private syncMemberFormValidators(): void {
    const ctrl = this.memberForm.controls.authUserId;
    ctrl.setValidators(this.directory() ? Validators.required : [Validators.required, Validators.pattern(UUID_PATTERN)]);
    ctrl.updateValueAndValidity();
  }

  async loadTasks(): Promise<void> {
    this.tasksLoading.set(true);
    this.tasksError.set(null);
    try {
      const page = await firstValueFrom(this.api.tasks(this.id(), {
        page: this.taskPage(), size: this.taskSize(), search: this.taskSearch.value.trim(),
        status: this.taskStatusFilter.value, priority: this.taskPriorityFilter.value,
      }));
      this.tasks.set(page.content);
      this.taskTotal.set(page.totalElements);
    } catch (err) {
      this.tasksError.set(errorMessage(err));
    } finally {
      this.tasksLoading.set(false);
    }
  }

  onTaskPage(e: PageEvent): void {
    this.taskPage.set(e.pageIndex);
    this.taskSize.set(e.pageSize);
    void this.loadTasks();
  }

  /** Runs an action and shows a snackbar; returns whether it worked. */
  private async run(action: () => Promise<unknown>, done: string): Promise<boolean> {
    this.saving.set(true);
    try {
      await action();
      this.snack.open(done, undefined, { duration: 2500 });
      return true;
    } catch (err) {
      this.snack.open(errorMessage(err), 'Dismiss', { duration: 6000 });
      return false;
    } finally {
      this.saving.set(false);
    }
  }

  // ---- project ----

  async changeProjectStatus(status: ProjectStatus): Promise<void> {
    const ok = await this.run(async () => {
      this.project.set(await firstValueFrom(this.api.updateProjectStatus(this.id(), this.orgId, status)));
    }, 'Project status updated');
    if (!ok) {
      // Put the old value back in the select.
      this.project.update(p => (p ? { ...p } : p));
    }
  }

  async deleteProject(): Promise<void> {
    if (!confirm(`Delete project "${this.project()?.name}" and all its tasks? This cannot be undone.`)) return;
    if (await this.run(() => firstValueFrom(this.api.deleteProject(this.id(), this.orgId)), 'Project deleted')) {
      await this.router.navigateByUrl('/projects');
    }
  }

  // ---- tasks ----

  // resetForm (not reset) also clears the 'submitted' flag, so no 'required' errors show on the empty form.
  async createTask(dir: FormGroupDirective): Promise<void> {
    if (this.taskForm.invalid) {
      this.taskForm.markAllAsTouched();
      return;
    }
    this.taskFormError.set(null);
    const v = this.taskForm.getRawValue();
    this.saving.set(true);
    try {
      await firstValueFrom(this.api.createTask({
        title: v.title!.trim(), description: v.description || null, projectId: this.id(),
        priority: v.priority!, dueDate: toInstant(v.dueDate),
      }));
      dir.resetForm({ title: '', description: '', priority: 'MEDIUM', dueDate: null });
      await this.loadTasks();
    } catch (err) {
      this.taskFormError.set(errorMessage(err));
    } finally {
      this.saving.set(false);
    }
  }

  async changeTaskStatus(task: Task, status: TaskStatus): Promise<void> {
    await this.run(() => firstValueFrom(this.api.updateTaskStatus(task.id, this.id(), status)), 'Task updated');
    await this.loadTasks();   // on failure this also puts the old value back in the select
  }

  async assign(task: Task, profileId: string): Promise<void> {
    const person = this.peopleById().get(profileId);
    if (!person) return;
    await this.run(() => firstValueFrom(this.api.assignTask(task.id, this.id(), person.authUserId)), `Assigned to ${person.name}`);
    await this.loadTasks();
  }

  async assignByAuthId(dir: FormGroupDirective): Promise<void> {
    if (this.assignForm.invalid) {
      this.assignForm.markAllAsTouched();
      return;
    }
    const { taskId, authUserId } = this.assignForm.getRawValue();
    if (await this.run(() => firstValueFrom(this.api.assignTask(taskId, this.id(), authUserId.trim())), 'Task assigned')) {
      dir.resetForm({ taskId: '', authUserId: '' });
      await this.loadTasks();
    }
  }

  async deleteTask(task: Task): Promise<void> {
    if (!confirm(`Delete task "${task.title}"?`)) return;
    if (await this.run(() => firstValueFrom(this.api.deleteTask(task.id, this.id())), 'Task deleted')) {
      await this.loadTasks();
    }
  }

  // ---- members ----

  async addMember(dir: FormGroupDirective): Promise<void> {
    if (this.memberForm.invalid) {
      this.memberForm.markAllAsTouched();
      return;
    }
    this.memberFormError.set(null);
    const { authUserId, role } = this.memberForm.getRawValue();
    this.saving.set(true);
    try {
      await firstValueFrom(this.api.addMember(this.id(), authUserId.trim(), role));
      dir.resetForm({ authUserId: '', role: 'EDITOR' });
      await this.loadMembers();
    } catch (err) {
      this.memberFormError.set(errorMessage(err));
    } finally {
      this.saving.set(false);
    }
  }

  async changeMemberRole(member: ProjectMember, role: ProjectRole): Promise<void> {
    await this.run(() => firstValueFrom(this.api.changeMemberRole(this.id(), member.userId, role)), 'Role updated');
    await this.loadMembers();
  }

  async removeMember(member: ProjectMember): Promise<void> {
    if (!confirm(`Remove ${this.personName(member.userId)} from this project?`)) return;
    if (await this.run(() => firstValueFrom(this.api.removeMember(this.id(), member.userId)), 'Member removed')) {
      await this.loadMembers();
    }
  }
}
