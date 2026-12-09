package com.sisait.springbootmvp;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class SpringBootMvpApplication {

	public static void main(String[] args) {
		SpringApplication.run(SpringBootMvpApplication.class, args);
	}

}
