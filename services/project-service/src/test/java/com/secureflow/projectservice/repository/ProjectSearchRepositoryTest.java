package com.secureflow.projectservice.repository;

import com.secureflow.projectservice.entity.Project;
import com.secureflow.projectservice.entity.ProjectMember;
import com.secureflow.projectservice.entity.ProjectMemberRole;
import com.secureflow.projectservice.entity.ProjectStatus;
import com.secureflow.projectservice.entity.Task;
import com.secureflow.projectservice.entity.TaskPriority;
import com.secureflow.projectservice.entity.TaskStatus;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

// Runs the project and task search queries against an in-memory H2 database.
@DataJpaTest
class ProjectSearchRepositoryTest {

    private final UUID orgId = UUID.randomUUID();
    private final UUID otherOrgId = UUID.randomUUID();
    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private ProjectMemberRepository memberRepository;

    @Autowired
    private TaskRepository taskRepository;

    private Project aliceOwns;
    private Project bobOwnsAliceMember;

    @BeforeEach
    void setUp() {
        aliceOwns = project("Apollo launch", orgId, alice, ProjectStatus.ACTIVE);
        bobOwnsAliceMember = project("Gemini docs", orgId, bob, ProjectStatus.PLANNING);
        project("Mercury budget", orgId, bob, ProjectStatus.ACTIVE);          // Alice has no access
        project("Apollo clone", otherOrgId, alice, ProjectStatus.ACTIVE);     // other organization

        ProjectMember membership = new ProjectMember();
        membership.setProjectId(bobOwnsAliceMember.getId());
        membership.setUserId(alice);
        membership.setRole(ProjectMemberRole.VIEWER);
        memberRepository.save(membership);
    }

    private Project project(String name, UUID org, UUID owner, ProjectStatus status) {
        Project p = new Project();
        p.setName(name);
        p.setDescription(name + " description");
        p.setOrganizationId(org);
        p.setOwnerId(owner);
        p.setStatus(status);
        return projectRepository.save(p);
    }

    private List<String> names(UUID visibleTo, ProjectStatus status, String like) {
        return projectRepository.findAll(
                        ProjectSpecifications.search(orgId, visibleTo, status, like),
                        PageRequest.of(0, 20, Sort.by("name")))
                .map(Project::getName)
                .getContent();
    }

    @Test
    void memberSeesOwnedAndMemberProjectsOnly() {
        assertEquals(List.of("Apollo launch", "Gemini docs"), names(alice, null, null));
    }

    @Test
    void organizationAdminSeesEveryProjectInOrganization() {
        assertEquals(List.of("Apollo launch", "Gemini docs", "Mercury budget"), names(null, null, null));
    }

    @Test
    void statusAndSearchFiltersCombineWithVisibility() {
        assertEquals(List.of("Apollo launch"), names(alice, ProjectStatus.ACTIVE, null));
        assertEquals(List.of("Gemini docs"), names(alice, null, "%gemini%"));
        assertEquals(List.of(), names(alice, null, "%mercury%"));
    }

    @Test
    void searchTreatsWildcardsLiterally() {
        // "%" typed by a user is escaped by Paging.likePattern to \%; nothing contains a literal %.
        assertEquals(List.of(), names(null, null, "%\\%%"));
    }

    @Test
    void taskSearchFiltersByStatusPriorityAssigneeAndText() {
        UUID projectId = aliceOwns.getId();
        task(projectId, "Write launch plan", TaskStatus.TODO, TaskPriority.HIGH, alice);
        task(projectId, "Book venue", TaskStatus.IN_PROGRESS, TaskPriority.LOW, bob);
        task(bobOwnsAliceMember.getId(), "Other project task", TaskStatus.TODO, TaskPriority.HIGH, alice);

        assertEquals(2, tasks(projectId, null, null, null, null).size());
        assertEquals(List.of("Write launch plan"), tasks(projectId, TaskStatus.TODO, null, null, null));
        assertEquals(List.of("Book venue"), tasks(projectId, null, TaskPriority.LOW, null, null));
        assertEquals(List.of("Book venue"), tasks(projectId, null, null, bob, null));
        assertEquals(List.of("Write launch plan"), tasks(projectId, null, null, null, "%plan%"));
    }

    private void task(UUID projectId, String title, TaskStatus status, TaskPriority priority, UUID assignee) {
        Task t = new Task();
        t.setProjectId(projectId);
        t.setTitle(title);
        t.setStatus(status);
        t.setPriority(priority);
        t.setAssignedTo(assignee);
        t.setCreatedBy(alice);
        taskRepository.save(t);
    }

    private List<String> tasks(UUID projectId, TaskStatus status, TaskPriority priority, UUID assignee, String like) {
        return taskRepository.findAll(
                        TaskSpecifications.search(projectId, status, priority, assignee, like),
                        PageRequest.of(0, 20, Sort.by("title")))
                .map(Task::getTitle)
                .getContent();
    }
}
