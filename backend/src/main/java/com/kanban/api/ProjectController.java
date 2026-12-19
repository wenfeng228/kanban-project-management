package com.kanban.api;

import com.kanban.domain.ProjectService;
import com.kanban.security.OwnerPrincipal;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/projects")
public class ProjectController {
    private final ProjectService projects;
    private final ApiMapper mapper;

    public ProjectController(ProjectService projects, ApiMapper mapper) {
        this.projects = projects;
        this.mapper = mapper;
    }

    @GetMapping
    public List<ApiDtos.Project> list(@AuthenticationPrincipal OwnerPrincipal owner) {
        return projects.listProjects(owner.ownerId()).stream().map(mapper::toProject).toList();
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApiDtos.Project> create(@AuthenticationPrincipal OwnerPrincipal owner,
                                                   @Valid @RequestBody ApiDtos.NameRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(mapper.toProject(projects.createProject(owner.ownerId(), request.name())));
    }

    @GetMapping("/{id}")
    public ApiDtos.Project get(@AuthenticationPrincipal OwnerPrincipal owner, @PathVariable Long id) {
        return mapper.toProject(projects.getProject(owner.ownerId(), id));
    }

    @PatchMapping(value = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiDtos.Project rename(@AuthenticationPrincipal OwnerPrincipal owner, @PathVariable Long id,
                                  @Valid @RequestBody ApiDtos.NameRequest request) {
        return mapper.toProject(projects.renameProject(owner.ownerId(), id, request.name()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal OwnerPrincipal owner, @PathVariable Long id) {
        projects.deleteProject(owner.ownerId(), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/board")
    public ApiDtos.Board board(@AuthenticationPrincipal OwnerPrincipal owner, @PathVariable Long id) {
        return mapper.toBoard(projects.getBoard(owner.ownerId(), id));
    }
}
