package com.nexus.api;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import org.springframework.resilience.annotation.EnableResilientMethods;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@OpenAPIDefinition(info = @Info(title = "NEXUS API", version = "v1"))
@EnableScheduling
@EnableResilientMethods
@SpringBootApplication
public class NexusApiApplication {

	public static void main(String[] args) {
		SpringApplication.run(NexusApiApplication.class, args);
	}

}
