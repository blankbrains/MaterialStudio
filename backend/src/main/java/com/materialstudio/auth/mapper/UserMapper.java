package com.materialstudio.auth.mapper;

import com.materialstudio.auth.model.User;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface UserMapper {
    User findByUsername(@Param("username") String username);

    User findById(@Param("id") long id);

    int insert(User user);
}
