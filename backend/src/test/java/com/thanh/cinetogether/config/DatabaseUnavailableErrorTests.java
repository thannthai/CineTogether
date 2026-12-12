package com.thanh.cinetogether.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * A database that does not answer is a fault of the service for a while, not a bug: the answer is 503 with a code the client can rely on,
 * never a 500, and never the text of the cause (it names hosts and pools). A real bug still is a 500.
 */
class DatabaseUnavailableErrorTests {

    @RestController
    static class Failing {

        @GetMapping("/no-transaction")
        String noTransaction() {
            throw new CannotCreateTransactionException("Could not open JPA EntityManager for transaction: secret-host:5432");
        }

        @GetMapping("/no-connection")
        String noConnection() {
            throw new CannotGetJdbcConnectionException("Failed to obtain JDBC Connection: secret-host:5432");
        }

        @GetMapping("/bug")
        String bug() {
            throw new DataIntegrityViolationException("a real bug");
        }

    }

    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new Failing()).setControllerAdvice(new GlobalExceptionHandler()).build();

    @Test
    void aTransactionThatCannotBeOpenedIsServiceUnavailable() throws Exception {
        String body = mockMvc.perform(get("/no-transaction"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("secret-host");
    }

    @Test
    void aConnectionThatCannotBeGotIsServiceUnavailable() throws Exception {
        String body = mockMvc.perform(get("/no-connection"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("secret-host");
    }

    // Only a database that is out of reach is "unavailable": other data errors are bugs and stay errors of the server.
    @Test
    void anotherDataErrorIsNotHiddenAsUnavailable() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> mockMvc.perform(get("/bug")))
                .hasRootCauseInstanceOf(DataIntegrityViolationException.class);
    }

}
