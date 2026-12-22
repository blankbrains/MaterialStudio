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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TaskProcessorTest {

    @Mock TaskMapper taskMapper;
    @Mock TaskAssetMapper taskAssetMapper;
    @Mock TaskStageLogMapper logMapper;
    @Mock TaskStateMachine stateMachine;
    @Mock MockScenarioRegistry scenarios;

    StageHandler assetCheck;
    StageHandler generate;
    StageHandler finalizeStage;

    TaskProcessor processor;
    MockScenario scenario;

    @BeforeEach
    void setUp() {
        assetCheck = mock(StageHandler.class);
        generate = mock(StageHandler.class);
        finalizeStage = mock(StageHandler.class);
        lenient().when(assetCheck.stage()).thenReturn(TaskStage.ASSET_CHECK);
        lenient().when(generate.stage()).thenReturn(TaskStage.GENERATE);
        lenient().when(finalizeStage.stage()).thenReturn(TaskStage.FINALIZE);
        lenient().when(assetCheck.startMessage()).thenReturn("开始素材检查");
        lenient().when(generate.startMessage()).thenReturn("开始模拟生成");
        lenient().when(finalizeStage.startMessage()).thenReturn("开始结果整理");
        lenient().when(assetCheck.successMessage(any())).thenReturn("素材可用");
        lenient().when(generate.successMessage(any())).thenReturn("已生成");
        lenient().when(finalizeStage.successMessage(any())).thenReturn("结果已就绪");

        Task task = new Task();
        task.setId(42L);
        task.setTemplateId("demo-postcard");
        task.setStatus("PROCESSING");
        task.setCurrentStage("ASSET_CHECK");
        task.setTemplateTitle("旅行明信片");

        lenient().when(taskMapper.findById(42L)).thenReturn(task);
        lenient().when(taskAssetMapper.findByTaskId(42L)).thenReturn(List.of());
        lenient().when(stateMachine.markProcessing(42L)).thenReturn(true);
        lenient().when(stateMachine.advanceStage(anyLong(), anyString(), anyString(), anyInt())).thenReturn(true);
        lenient().when(stateMachine.markSucceeded(anyLong(), anyString())).thenReturn(true);
        lenient().when(stateMachine.markFailed(anyLong(), anyString(), anyString(), anyString())).thenReturn(true);

        scenario = emptyScenario();
        lenient().when(scenarios.current()).thenAnswer(inv -> scenario);
        lenient().when(scenarios.shouldFail(any())).thenAnswer(inv -> {
            String s = inv.getArgument(0);
            return s.equals(scenario.failStage());
        });
        lenient().when(scenarios.shouldPauseBefore(any())).thenReturn(false);
        lenient().when(scenarios.shouldPauseAfter(any())).thenReturn(false);

        processor = new TaskProcessor(taskMapper, taskAssetMapper, logMapper, stateMachine, scenarios,
                List.of(assetCheck, generate, finalizeStage), Runnable::run);
    }

    private static MockScenario emptyScenario() {
        return new MockScenario(Map.of("ASSET_CHECK", 0L, "GENERATE", 0L, "FINALIZE", 0L), null, null, null, null);
    }

    private static TaskStageLog captorLog(ArgumentCaptor<TaskStageLog> captor, int index) {
        return captor.getAllValues().get(index);
    }

    @Test
    @DisplayName("P1: 正常任务按 ASSET_CHECK → GENERATE → FINALIZE 顺序执行，每步独立落 STARTED/SUCCEEDED 日志并最终成功")
    void processesStagesInOrder() {
        processor.process(42L);

        InOrder order = inOrder(assetCheck, generate, finalizeStage, stateMachine);
        order.verify(stateMachine).markProcessing(42L);
        order.verify(assetCheck).execute(any());
        order.verify(generate).execute(any());
        order.verify(finalizeStage).execute(any());
        order.verify(stateMachine).markSucceeded(eq(42L), startsWith("/api/files/results/42"));
        verify(stateMachine, never()).markFailed(anyLong(), anyString(), anyString(), anyString());

        ArgumentCaptor<TaskStageLog> captor = ArgumentCaptor.forClass(TaskStageLog.class);
        verify(logMapper, times(6)).insert(captor.capture());
        List<String> seq = captor.getAllValues().stream().map(l -> l.getStage() + ":" + l.getEvent()).toList();
        assertEquals(List.of("ASSET_CHECK:STARTED", "ASSET_CHECK:SUCCEEDED",
                "GENERATE:STARTED", "GENERATE:SUCCEEDED",
                "FINALIZE:STARTED", "FINALIZE:SUCCEEDED"), seq);
    }

    @Test
    @DisplayName("P2: GENERATE 阶段失败后不执行 FINALIZE，日志记录 FAILED，状态标记 failed_stage=GENERATE")
    void stopsAfterGenerateFailure() {
        scenario = new MockScenario(Map.of("ASSET_CHECK", 0L, "GENERATE", 0L, "FINALIZE", 0L),
                "GENERATE", "模拟生成失败（mock）", null, null);

        processor.process(42L);

        verify(assetCheck, times(1)).execute(any());
        verify(generate, never()).execute(any());
        verify(finalizeStage, never()).execute(any());
        verify(stateMachine, never()).markSucceeded(anyLong(), anyString());

        ArgumentCaptor<TaskStageLog> captor = ArgumentCaptor.forClass(TaskStageLog.class);
        verify(logMapper, times(4)).insert(captor.capture());
        List<String> seq = captor.getAllValues().stream().map(l -> l.getStage() + ":" + l.getEvent()).toList();
        assertEquals(List.of("ASSET_CHECK:STARTED", "ASSET_CHECK:SUCCEEDED",
                "GENERATE:STARTED", "GENERATE:FAILED"), seq,
                "应在 GENERATE 阶段失败且不出现 FINALIZE 日志");
        verify(stateMachine).markFailed(42L, "GENERATE", "MOCK_INJECTED", "模拟生成失败（mock）");
    }

    @Test
    @DisplayName("P2: ASSET_CHECK 阶段失败：GENERATE/FINALIZE 均不执行")
    void stopsAfterAssetCheckFailure() {
        scenario = new MockScenario(Map.of("ASSET_CHECK", 0L, "GENERATE", 0L, "FINALIZE", 0L),
                "ASSET_CHECK", "素材检查失败（mock）", null, null);

        processor.process(42L);

        verify(assetCheck, never()).execute(any());
        verify(generate, never()).execute(any());
        verify(finalizeStage, never()).execute(any());
        verify(stateMachine).markFailed(42L, "ASSET_CHECK", "MOCK_INJECTED", "素材检查失败（mock）");
        verify(stateMachine, never()).markSucceeded(anyLong(), anyString());
    }

    @Test
    @DisplayName("P2: FINALIZE 阶段失败：记录 failed_stage=FINALIZE，永不 markSucceeded")
    void finalizeFailure() {
        scenario = new MockScenario(Map.of("ASSET_CHECK", 0L, "GENERATE", 0L, "FINALIZE", 0L),
                "FINALIZE", null, null, null);

        processor.process(42L);

        verify(assetCheck).execute(any());
        verify(generate).execute(any());
        verify(finalizeStage, never()).execute(any());
        verify(stateMachine).markFailed(42L, "FINALIZE", "MOCK_INJECTED", "模拟生成失败（mock）");
        verify(stateMachine, never()).markSucceeded(anyLong(), anyString());
    }

    @Test
    @DisplayName("P2: 处理器抛未预期异常 → 兜底标记 FAILED(INTERNAL_ERROR)，不向上抛出，后续阶段不执行")
    void handlerExceptionIsCaughtAndMarkedFailed() {
        doThrow(new StageFailedException("GENERATION_ERROR", "图片处理异常"))
                .when(generate).execute(any());

        assertDoesNotThrow(() -> processor.process(42L));

        verify(stateMachine).markFailed(42L, "GENERATE", "GENERATION_ERROR", "图片处理异常");
        verify(finalizeStage, never()).execute(any());
        verify(stateMachine, never()).markSucceeded(anyLong(), anyString());
    }

    @Test
    @DisplayName("P2: 处理器抛受检/运行期异常（非 StageFailedException）→ 兜底 INTERNAL_ERROR")
    void runtimeExceptionIsCaught() {
        doThrow(new IllegalStateException("boom")).when(assetCheck).execute(any());

        assertDoesNotThrow(() -> processor.process(42L));

        verify(stateMachine).markFailed(42L, "ASSET_CHECK", "INTERNAL_ERROR", "任务处理异常");
        verify(generate, never()).execute(any());
    }

    @Test
    @DisplayName("幂等：任务不在 PENDING（已经被执行/到终态）时不执行任何阶段")
    void skipsWhenAlreadyFinal() {
        when(stateMachine.markProcessing(99L)).thenReturn(false);

        processor.process(99L);

        verify(assetCheck, never()).execute(any());
        verify(generate, never()).execute(any());
        verify(finalizeStage, never()).execute(any());
    }

    @Test
    @DisplayName("失败消息为空时使用默认文案「模拟生成失败（mock）」")
    void defaultFailureMessage() {
        scenario = new MockScenario(Map.of("ASSET_CHECK", 0L, "GENERATE", 0L, "FINALIZE", 0L),
                "GENERATE", null, null, null);

        processor.process(42L);

        verify(stateMachine).markFailed(eq(42L), eq("GENERATE"), eq("MOCK_INJECTED"), eq("模拟生成失败（mock）"));
    }

    @Test
    @DisplayName("dispatch 被线程池拒绝时任务标记 QUEUE_OVERFLOW")
    void rejectedExecutionMarksFailed() {
        var rejecting = new TaskProcessor(taskMapper, taskAssetMapper, logMapper, stateMachine, scenarios,
                List.of(assetCheck, generate, finalizeStage), r -> { throw new java.util.concurrent.RejectedExecutionException("full"); });

        rejecting.dispatch(42L);

        verify(stateMachine).markFailed(42L, "QUEUED", "QUEUE_OVERFLOW", "任务队列已满，请稍后重试");
    }

    @Test
    @DisplayName("阶段耗时来自场景快照（durations）")
    void respectsScenarioDurations() {
        scenario = new MockScenario(Map.of("ASSET_CHECK", 30L, "GENERATE", 0L, "FINALIZE", 0L), null, null, null, null);
        long start = System.nanoTime();
        processor.process(42L);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        assertTrue(elapsedMs >= 25, "期望至少有 ASSET_CHECK 的 30ms 模拟耗时，实际 " + elapsedMs + "ms");
    }
}
