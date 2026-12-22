package com.materialstudio.task.mapper;

import com.materialstudio.task.model.Task;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface TaskMapper {
    int insert(Task task);

    Task findById(@Param("id") long id);

    Task findByIdAndUser(@Param("id") long id, @Param("userId") long userId);

    List<Task> findPageByUser(@Param("userId") long userId, @Param("statuses") List<String> statuses,
                              @Param("offset") int offset, @Param("size") int size);

    long countByUser(@Param("userId") long userId, @Param("statuses") List<String> statuses);

    int countActiveByUser(@Param("userId") long userId);

    int markProcessing(@Param("id") long id);

    int advanceStage(@Param("id") long id, @Param("from") String from, @Param("to") String to,
                     @Param("progress") int progress);

    int markSucceeded(@Param("id") long id, @Param("resultUrl") String resultUrl);

    int markFailed(@Param("id") long id, @Param("stage") String stage, @Param("code") String code,
                   @Param("message") String message);

    List<Task> findUnfinished();

    int markInterrupted(@Param("id") long id, @Param("message") String message);
}
