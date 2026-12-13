package com.grup22.eventreg;

import com.grup22.eventreg.domain.EventRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-35 / SR-15 (ADR-003): a request without a valid login is rejected with 401 UNAUTHENTICATED,
 * using the SR-14 error body, and changes no stored data. The health check stays open (NFR-3).
 *
 * First TDD cycle of EVR-35: only the "no login" rule. Role rules (403 FORBIDDEN for a role that is
 * not allowed) follow in the next cycle, once the in-memory demo users exist.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class RoleAuthorizationIT {

    /** Before the registration deadline of the event below. */
    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");

    private static final String VALID_EVENT = """
            {"title": "Board game night", "capacity": 1,
             "registrationDeadline": "2026-12-20T18:00:00Z",
             "startTime": "2026-12-21T18:00:00Z", "endTime": "2026-12-21T21:00:00Z",
             "organizerId": "ORG-01"}
            """;

    @Autowired MockMvc mvc;
    @Autowired EventRepository events;
    @Autowired TestClock clock;

    @BeforeEach
    void setClock() {
        clock.setTo(NOW);
    }

    /** The TestClock bean is shared by all test classes: put it back so later tests are not affected. */
    @AfterEach
    void resetClock() {
        clock.setTo(NOW);
    }

    @Test
    void createEventWithoutLoginIsRejectedAsUnauthenticated() throws Exception {
        long eventsBefore = events.count();

        mvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON).content(VALID_EVENT))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertThat(events.count()).isEqualTo(eventsBefore);
    }

    @Test
    void healthCheckStaysOpenWithoutLogin() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }
}
