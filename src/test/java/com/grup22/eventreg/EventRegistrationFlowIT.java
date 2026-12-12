package com.grup22.eventreg;

import com.grup22.eventreg.domain.EventRepository;
import com.grup22.eventreg.domain.RegistrationRepository;
import com.jayway.jsonpath.JsonPath;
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

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-15, part A: create an event, register, list and cancel through the REST API.
 *
 * The class is not @Transactional on purpose: every request commits its own transaction, so the list
 * is read from the database and not from objects of an earlier request. The test deletes its own data.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
class EventRegistrationFlowIT {

    /** Before the registration deadline of the event. */
    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");

    @Autowired MockMvc mvc;
    @Autowired EventRepository events;
    @Autowired RegistrationRepository registrations;
    @Autowired TestClock clock;

    private String eventId;

    @BeforeEach
    void createEventWithTwoPlaces() throws Exception {
        clock.setTo(NOW);
        eventId = idOf(postJson("/api/events", """
                {"title": "Board game night", "capacity": 2,
                 "registrationDeadline": "2026-12-20T18:00:00Z",
                 "startTime": "2026-12-21T18:00:00Z", "endTime": "2026-12-21T21:00:00Z",
                 "organizerId": "ORG-01"}
                """).andExpect(status().isCreated()));
    }

    /** The clock and the database are shared by all test classes. */
    @AfterEach
    void deleteOwnDataAndResetClock() {
        UUID id = UUID.fromString(eventId);
        registrations.deleteAll(registrations.findByEventIdOrderByRequestedAtAsc(id));
        events.deleteById(id);
        clock.setTo(NOW);
    }

    /** AC1 */
    @Test
    void registeredStudentsAreListedInOrderOfRequestTime() throws Exception {
        // The later request is sent first, so the order cannot come from the order of insertion.
        clock.setTo(NOW.plus(Duration.ofMinutes(5)));
        register("S-0002");
        clock.setTo(NOW);
        register("S-0001");

        list()
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].studentId").value("S-0001"))
                .andExpect(jsonPath("$[0].status").value("REGISTERED"))
                .andExpect(jsonPath("$[0].requestedAt").value("2026-12-10T09:00:00Z"))
                .andExpect(jsonPath("$[1].studentId").value("S-0002"))
                .andExpect(jsonPath("$[1].status").value("REGISTERED"))
                .andExpect(jsonPath("$[1].requestedAt").value("2026-12-10T09:05:00Z"));
    }

    /** AC2 */
    @Test
    void cancelledEntryStaysInTheListAndTheOtherEntryDoesNotChange() throws Exception {
        String first = register("S-0001");
        clock.advance(Duration.ofMinutes(5));
        String second = register("S-0002");

        cancel(first);

        list()
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(first))
                .andExpect(jsonPath("$[0].status").value("CANCELLED"))
                .andExpect(jsonPath("$[1].id").value(second))
                .andExpect(jsonPath("$[1].status").value("REGISTERED"));
    }

    /** AC3: the waiting list is empty, so the test stays valid when SR-6 and SR-8 (EVR-22) are added. */
    @Test
    void placeFreedByACancellationCanBeTakenByAnotherStudent() throws Exception {
        String first = register("S-0001");
        clock.advance(Duration.ofMinutes(5));
        register("S-0002"); // the event is full

        cancel(first);
        clock.advance(Duration.ofMinutes(5));
        register("S-0003");

        list()
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].status").value("CANCELLED"))
                .andExpect(jsonPath("$[1].status").value("REGISTERED"))
                .andExpect(jsonPath("$[2].studentId").value("S-0003"))
                .andExpect(jsonPath("$[2].status").value("REGISTERED"));
    }

    // --- API calls ----------------------------------------------------------------------------

    private String register(String studentId) throws Exception {
        return idOf(postJson("/api/events/" + eventId + "/registrations", "{\"studentId\": \"" + studentId + "\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.studentId").value(studentId))
                .andExpect(jsonPath("$.status").value("REGISTERED")));
    }

    /** EVR-21 / EVR-19 add the caller's identity to this request; only this method changes then. */
    private void cancel(String registrationId) throws Exception {
        mvc.perform(post("/api/registrations/" + registrationId + "/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(registrationId))
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    private ResultActions list() throws Exception {
        return mvc.perform(get("/api/events/" + eventId + "/registrations")).andExpect(status().isOk());
    }

    private ResultActions postJson(String url, String body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String idOf(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
