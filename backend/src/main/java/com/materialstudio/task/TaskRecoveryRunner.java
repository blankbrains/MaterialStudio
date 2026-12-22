package com.materialstudio.task;

import com.materialstudio.config.AppProperties;
import com.materialstudio.task.mapper.TaskMapper;
import com.materialstudio.task.mapper.TaskStageLogMapper;
import com.materialstudio.task.model.Task;
import com.materialstudio.task.model.TaskStageLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 启动恢复（重启边界）：默认 mark-failed —— 把上次进程遗留的 PENDING/PROCESSING 任务标记为
 * FAILED(STAGE_INTERRUPTED)，failed_stage 为原当前阶段；不尝试自动续跑。
 */
@Component
public class TaskRecoveryRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(TaskRecoveryRunner.class);
    static final String INTERRUPTED_MESSAGE = "服务重启导致任务中断，请重新提交";

    private final TaskStateMachine stateMachine;
    private final TaskMapper taskMapper;
    private final TaskStageLogMapper logMapper;
    private final AppProperties props;

    public TaskRecoveryRunner(TaskStateMachine stateMachine, TaskMapper taskMapper, TaskStageLogMapper logMapper,
                              AppProperties props) {
        this.stateMachine = stateMachine;
        this.taskMapper = taskMapper;
        this.logMapper = logMapper;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        String strategy = props.task().recoveryOnStartup();
        if (!"mark-failed".equalsIgnoreCase(strategy)) {
            // off：不处理（离线/无库启动验证时可用）；resume：预留未实现，同样跳过
            log.info("启动恢复策略为 {}，跳过 mark-failed 处理", strategy);
            return;
        }
        var unfinished = taskMapper.findUnfinished();
        if (unfinished.isEmpty()) {
            return;
        }
        for (Task t : unfinished) {
            int updated = taskMapper.markInterrupted(t.getId(), INTERRUPTED_MESSAGE);
            if (updated > 0) {
                TaskStageLog l = new TaskStageLog();
                l.setTaskId(t.getId());
                l.setStage(t.getCurrentStage());
                l.setEvent("FAILED");
                l.setMessage(INTERRUPTED_MESSAGE);
                l.setDurationMs(0);
                logMapper.insert(l);
            }
        }
        log.warn("启动恢复：已将 {} 个遗留未完成任务标记为 FAILED(STAGE_INTERRUPTED)", unfinished.size());
    }
}
