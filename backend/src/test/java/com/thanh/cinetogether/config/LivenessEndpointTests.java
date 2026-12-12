package com.thanh.cinetogether.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import com.thanh.cinetogether.TestcontainersConfiguration;

/**
 * The hosting platform restarts the service when its health check does not answer in time. The check it uses must say only whether the
 * process is alive (liveness), not whether the database answers: when the database hiccups, a restart does not help, it only makes the
 * rooms lose their connections. A health indicator that is always DOWN stands for a database that is gone.
 */
@Import({ TestcontainersConfiguration.class, LivenessEndpointTests.DatabaseThatIsGone.class })
@SpringBootTest
@AutoConfigureMockMvc
class LivenessEndpointTests {

    @TestConfiguration(proxyBeanMethods = false)
    static class DatabaseThatIsGone {

        @Bean
        HealthIndicator databaseThatIsGone() {
            return () -> Health.down().build();
        }

    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void livenessIsPublicAndShowsOnlyTheStatus() throws Exception {
        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    void livenessAnswersAHeadRequestWithoutAToken() throws Exception {
        mockMvc.perform(head("/actuator/health/liveness")).andExpect(status().isOk());
    }

    @Test
    void livenessStaysUpWhileTheFullHealthIsDown() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isServiceUnavailable());
        mockMvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
    }

    // Only liveness is opened: the other parts of the health endpoint still need a token.
    @Test
    void theOtherHealthPathsStillNeedAToken() throws Exception {
        for (String path : new String[] { "/actuator/health/readiness", "/actuator/health/databaseThatIsGone", "/actuator/health/liveness/x" }) {
            mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
    }

}
