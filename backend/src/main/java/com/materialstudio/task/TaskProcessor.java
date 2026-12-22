package com.materialstudio.task;

import com.materialstudio.simulation.MockScenario;
import com.materialstudio.simulation.MockScenarioRegistry;
import com.materialstudio.task.mapper.TaskAssetMapper;
import com.materialstudio.task.mapper.TaskMapper;
import com.materialstudio.task.mapper.TaskStageLogMapper;
import com.materialstudio.task.model.Task;
import com.materialstudio.task.model.TaskStage;
import com.materialstudio.task.model.TaskStageLog;
import com.materialstudio.task.stage.StageHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * 后台三阶段执行器：ASSET_CHECK -> GENERATE -> FINALIZE。
 * 每个阶段：读场景快照 -> STARTED 日志 -> (pauseBEFORE) -> 模拟耗时 -> 失败注入 -> 业务处理 -> (pauseAFTER) -> SUCCEEDED 日志 -> 推进阶段。
 * 失败即抛 StageFailedException 停止后续阶段；任何未预期异常兜底标记 FAILED(INTERNAL_ERROR)，不向线程池抛出。
 */
@Component
public class TaskProcessor implements TaskDispatchPort {
    private static final Logger log = LoggerFactory.getLogger(TaskProcessor.class);

    static final Map<TaskStage, Integer> PROGRESS_AFTER = Map.of(
            TaskStage.ASSET_CHECK, 35,
            TaskStage.GENERATE, 80);

    private final TaskMapper taskMapper;
    private final TaskAssetMapper taskAssetMapper;
    private final TaskStageLogMapper logMapper;
    private final TaskStateMachine stateMachine;
    private final MockScenarioRegistry scenarios;
    private final Map<TaskStage, StageHandler> handlers;
    private final Executor executor;

    public TaskProcessor(TaskMapper taskMapper, TaskAssetMapper taskAssetMapper, TaskStageLogMapper logMapper,
                         TaskStateMachine stateMachine, MockScenarioRegistry scenarios,
                         List<StageHandler> handlerList,
                         @Qualifier("taskExecutor") Executor executor) {
        this.taskMapper = taskMapper;
        this.taskAssetMapper = taskAssetMapper;
        this.logMapper = logMapper;
        this.stateMachine = stateMachine;
        this.scenarios = scenarios;
        this.handlers = handlerList.stream().collect(java.util.stream.Collectors.toMap(StageHandler::stage, h -> h));
        this.executor = executor;
    }

    /** 异步执行入口（线程池内运行）。 */
    @Override
    public void dispatch(long taskId) {
        try {
            executor.execute(() -> process(taskId));
        } catch (java.util.concurrent.RejectedExecutionException e) {
            log.warn("任务 {} 被线程池拒绝（队列已满）", taskId);
            stateMachine.markFailed(taskId, TaskStage.QUEUED.name(), "QUEUE_OVERFLOW", "任务队列已满，请稍后重试");
        }
    }

    /** 同步执行一个任务（测试可直接调用）。 */
    public void process(long taskId) {
        if (!stateMachine.markProcessing(taskId)) {
            log.info("任务 {} 状态不是 PENDING，跳过执行", taskId);
            return;
        }
        try {
            Task task = taskMapper.findById(taskId);
            if (task == null) {
                log.warn("任务 {} 不存在，跳过", taskId);
                return;
            }
            var ctx = new TaskContext(task, taskAssetMapper.findByTaskId(taskId));
            runStage(ctx, TaskStage.ASSET_CHECK, TaskStage.GENERATE);
            runStage(ctx, TaskStage.GENERATE, TaskStage.FINALIZE);
            runStage(ctx, TaskStage.FINALIZE, null);
            String resultUrl = "/api/files/results/" + taskId;
            stateMachine.markSucceeded(taskId, resultUrl);
            log.info("任务 {} 执行成功 resultUrl={}", taskId, resultUrl);
        } catch (StageFailedException e) {
            TaskStage stage = e.stage() != null ? e.stage() : currentStageOf(taskId);
            String message = e.getMessage() == null ? "处理失败" : e.getMessage();
            logMapper.insert(logEntry(taskId, stage.name(), "FAILED", message, e.durationMs()));
            stateMachine.markFailed(taskId, stage.name(), e.code(), message);
            log.warn("任务 {} 在阶段 {} 失败 code={} message={}", taskId, stage, e.code(), message);
        } catch (Exception e) {
            log.error("任务 {} 执行出现未预期异常", taskId, e);
            TaskStage stage = currentStageOf(taskId);
            logMapper.insert(logEntry(taskId, stage.name(), "FAILED", "任务处理异常", 0));
            stateMachine.markFailed(taskId, stage.name(), "INTERNAL_ERROR", "任务处理异常");
        }
    }

    private void runStage(TaskContext ctx, TaskStage stage, TaskStage next) {
        StageHandler handler = handlers.get(stage);
        if (handler == null) {
            throw new StageFailedException("NO_HANDLER", "缺少阶段处理器: " + stage);
        }
        long taskId = ctx.task().getId();
        MockScenario scenario = scenarios.current();
        long duration = scenario.durations().getOrDefault(stage.name(), 0L);

        logMapper.insert(logEntry(taskId, stage.name(), "STARTED", handler.startMessage(), 0));
        if (scenarios.shouldPauseBefore(stage.name())) {
            scenarios.awaitRelease(stage.name());
        }

        long startedNanos = System.nanoTime();
        sleepMillis(duration);
        if (scenarios.shouldFail(stage.name())) {
            String message = scenario.failMessage() != null && !scenario.failMessage().isBlank()
                    ? scenario.failMessage() : "模拟生成失败（mock）";
            long ms = (System.nanoTime() - startedNanos) / 1_000_000L;
            throw new StageFailedException("MOCK_INJECTED", message, stage, ms);
        }

        try {
            handler.execute(ctx);
        } catch (StageFailedException e) {
            if (e.stage() == null) {
                long ms = (System.nanoTime() - startedNanos) / 1_000_000L;
                throw new StageFailedException(e.code(), e.getMessage(), stage, ms);
            }
            throw e;
        }
        long ms = (System.nanoTime() - startedNanos) / 1_000_000L;

        if (scenarios.shouldPauseAfter(stage.name())) {
            scenarios.awaitRelease(stage.name());
        }
        logMapper.insert(logEntry(taskId, stage.name(), "SUCCEEDED", handler.successMessage(ctx), ms));
        if (next != null) {
            stateMachine.advanceStage(taskId, stage.name(), next.name(), PROGRESS_AFTER.getOrDefault(stage, 50));
        }
    }

    private void sleepMillis(long ms) {
        if (ms <= 0) return;
        long remaining = ms;
        while (remaining > 0) {
            long chunk = Math.min(remaining, 200);
            try {
                Thread.sleep(chunk);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new StageFailedException("INTERRUPTED", "任务执行被中断");
            }
            remaining -= chunk;
        }
    }

    private TaskStage currentStageOf(long taskId) {
        Task t = taskMapper.findById(taskId);
        if (t == null || t.getCurrentStage() == null) return TaskStage.QUEUED;
        try {
            return TaskStage.valueOf(t.getCurrentStage());
        } catch (IllegalArgumentException e) {
            return TaskStage.QUEUED;
        }
    }

    private static TaskStageLog logEntry(long taskId, String stage, String event, String message, long durationMs) {
        TaskStageLog l = new TaskStageLog();
        l.setTaskId(taskId);
        l.setStage(stage);
        l.setEvent(event);
        l.setMessage(message);
        l.setDurationMs(durationMs);
        return l;
    }
}
