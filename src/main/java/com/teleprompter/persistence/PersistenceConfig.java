package com.teleprompter.persistence;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;

@Configuration
@MapperScan("com.teleprompter.persistence")
public class PersistenceConfig {}
