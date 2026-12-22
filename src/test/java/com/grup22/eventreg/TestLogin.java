package com.grup22.eventreg;

import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

/**
 * EVR-35: HTTP Basic login for MockMvc tests. Tests run with the default demo password from
 * application.properties (DEMO_PASSWORD is not set in CI or in the test run).
 */
final class TestLogin {

    static final String DEMO_PASSWORD = "demo-password";

    private TestLogin() {
    }

    /** Logs in as the demo organizer ORG-01, who may call every API endpoint (SR-15). */
    static RequestPostProcessor asOrganizer() {
        return httpBasic("ORG-01", DEMO_PASSWORD);
    }

    /** Logs in as another demo organizer, e.g. ORG-02 (organizer of no test event; CL-4). */
    static RequestPostProcessor asOrganizer(String organizerId) {
        return httpBasic(organizerId, DEMO_PASSWORD);
    }

    /** Logs in as a demo student, e.g. S-0001. */
    static RequestPostProcessor asStudent(String studentId) {
        return httpBasic(studentId, DEMO_PASSWORD);
    }

    /**
     * A logged-in student without HTTP Basic, for tests that need more students than the three demo
     * users S-0001 to S-0003 (EVR-36). The login itself is tested with {@link #asStudent}.
     */
    static RequestPostProcessor asStudentOutsideTheDemoUsers(String studentId) {
        return user(studentId).roles("STUDENT");
    }
}
