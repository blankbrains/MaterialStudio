package com.materialstudio.task;

import com.materialstudio.common.AuthPrincipal;
import com.materialstudio.common.PageResult;
import com.materialstudio.task.dto.TaskDetailView;
import com.materialstudio.task.dto.TaskSubmitRequest;
import com.materialstudio.task.dto.TaskSubmitResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;

@RestController
@RequestMapping("/api/tasks")
public class TaskController {
    private final TaskService taskService;
    private final TaskQueryService queryService;

    public TaskController(TaskService taskService, TaskQueryService queryService) {
        this.taskService = taskService;
        this.queryService = queryService;
    }

    @PostMapping
    public ResponseEntity<TaskSubmitResponse> submit(@AuthenticationPrincipal AuthPrincipal principal,
                                                     @Valid @RequestBody TaskSubmitRequest req) {
        return ResponseEntity.status(202).body(taskService.submit(principal.userId(), req));
    }

    @GetMapping("/{id}")
    public TaskDetailView get(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable long id) {
        return queryService.getDetail(principal.userId(), id);
    }

    @GetMapping
    public PageResult<TaskDetailView> list(@AuthenticationPrincipal AuthPrincipal principal,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "20") int size,
                                           @RequestParam(required = false) String status) {
        List<String> statuses = null;
        if (status != null && !status.isBlank()) {
            statuses = Arrays.stream(status.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
        }
        return queryService.page(principal.userId(), page, size, statuses);
    }
}
