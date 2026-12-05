package com.grup22.eventreg;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class CampusEventRegistrationApplicationIT {

	@Test
	void contextLoads() {
	}

}
