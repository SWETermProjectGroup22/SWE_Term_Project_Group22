package com.grup22.eventreg;

import org.springframework.boot.SpringApplication;

public class TestCampusEventRegistrationApplication {

	public static void main(String[] args) {
		SpringApplication.from(CampusEventRegistrationApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
