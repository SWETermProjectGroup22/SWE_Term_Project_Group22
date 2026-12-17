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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static com.grup22.eventreg.TestLogin.asOrganizer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-27 AC4 (Requirements Lead, comment on EVR-27, 13 Dec; confirmed on EVR-44, OP-6, 17 Dec):
 * extraCapacity is required on POST /api/events. A missing value gives 400 VALIDATION_ERROR, a
 * negative value gives 400 EXTRA_CAPACITY_INVALID, 0 is allowed. There is no default (client, 13 Dec).
 * Each rejection leaves the stored events unchanged (SR-14).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class ExtraQuotaApiIT {

    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");

    private static final String EVENT_WITH_EXTRA_QUOTA_2 = """
            {"title": "Board game night", "capacity": 10, "extraCapacity": 2,
             "registrationDeadline": "2026-12-20T18:00:00Z",
             "startTime": "2026-12-21T18:00:00Z", "endTime": "2026-12-21T21:00:00Z",
             "organizerId": "ORG-01"}
            """;

    @Autowired MockMvc mvc;
    @Autowired EventRepository events;
    @Autowired TestClock clock;

    private long eventsBefore;

    @BeforeEach
    void countEventsAndSetClock() {
        clock.setTo(NOW);
        eventsBefore = events.count();
    }

    @AfterEach
    void resetClock() {
        clock.setTo(NOW);
    }

    @Test
    void eventWithoutExtraCapacityIsRejectedAsValidationError() throws Exception {
        String body = EVENT_WITH_EXTRA_QUOTA_2.replace("\"extraCapacity\": 2,", "");

        createEvent(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertThat(events.count()).isEqualTo(eventsBefore);
    }

    @Test
    void eventWithNegativeExtraCapacityIsRejectedWithItsOwnCode() throws Exception {
        String body = EVENT_WITH_EXTRA_QUOTA_2.replace("\"extraCapacity\": 2,", "\"extraCapacity\": -1,");

        createEvent(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EXTRA_CAPACITY_INVALID"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertThat(events.count()).isEqualTo(eventsBefore);
    }

    @Test
    void eventWithExtraCapacityZeroIsCreated() throws Exception {
        String body = EVENT_WITH_EXTRA_QUOTA_2.replace("\"extraCapacity\": 2,", "\"extraCapacity\": 0,");

        createEvent(body)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.extraCapacity").value(0));

        assertThat(events.count()).isEqualTo(eventsBefore + 1);
    }

    @Test
    void createdEventReturnsItsCapacityAndExtraCapacity() throws Exception {
        createEvent(EVENT_WITH_EXTRA_QUOTA_2)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.capacity").value(10))
                .andExpect(jsonPath("$.extraCapacity").value(2));

        assertThat(events.count()).isEqualTo(eventsBefore + 1);
    }

    private ResultActions createEvent(String body) throws Exception {
        return mvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON)
                .content(body).with(asOrganizer()));
    }
}
