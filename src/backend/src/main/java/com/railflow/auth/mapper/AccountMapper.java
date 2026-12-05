package com.railflow.auth.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

public interface AccountMapper {
    @Select("SELECT id, login_name, password_hash FROM railflow_account WHERE login_name = #{loginName}")
    Credentials find(@Param("loginName") String loginName);

    @Insert("INSERT INTO railflow_account (login_name, password_hash) VALUES (#{loginName}, #{passwordHash})")
    void insert(@Param("loginName") String loginName, @Param("passwordHash") String passwordHash);

    record Credentials(long id, String loginName, String passwordHash) {}
}
