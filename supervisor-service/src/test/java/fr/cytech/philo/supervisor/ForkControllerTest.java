package fr.cytech.philo.supervisor;

import fr.cytech.philo.core.supervisor.LockedForkTable;
import fr.cytech.philo.core.supervisor.NaiveForkTable;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Tests unitaires du contrôleur : les tables sont des mocks Mockito. */
@WebMvcTest(ForkController.class)
class ForkControllerTest {

    @TestConfiguration
    static class Metrics {
        @Bean
        MeterRegistry registry() {
            return new SimpleMeterRegistry();
        }
    }

    @Autowired
    MockMvc mvc;
    @MockBean
    NaiveForkTable naive;
    @MockBean
    LockedForkTable locked;

    // Paire accordée => HTTP 200 et la bonne table (locked) est utilisée
    @Test
    void grantedPairReturns200() throws Exception {
        when(locked.takePair(1, 1, 2)).thenReturn(true);
        when(locked.snapshot()).thenReturn(Map.of(1, 1, 2, 1));
        mvc.perform(post("/v2/locked/acquire").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"philosopher\":1,\"forks\":[1,2]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.granted").value(true));
        verify(naive, never()).takePair(anyInt(), anyInt(), anyInt());
    }

    // Paire refusée => HTTP 409 Conflict
    @Test
    void refusedPairReturns409() throws Exception {
        when(naive.takePair(0, 0, 1)).thenReturn(false);
        mvc.perform(post("/v2/unsafe/acquire").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"philosopher\":0,\"forks\":[0,1]}"))
                .andExpect(status().isConflict());
    }

    // Implémentation inconnue ou nombre de fourchettes incorrect => HTTP 400
    @Test
    void invalidRequestsReturn400() throws Exception {
        mvc.perform(post("/v2/other/acquire").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"philosopher\":0,\"forks\":[0,1]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/v2/locked/acquire").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"philosopher\":0,\"forks\":[0]}"))
                .andExpect(status().isBadRequest());
    }

    // API de la partie 2 : test de disponibilité puis prise d'une fourchette
    @Test
    void singleForkApi() throws Exception {
        when(naive.isAvailable(3)).thenReturn(true);
        mvc.perform(get("/v1/forks/3/available")).andExpect(jsonPath("$.available").value(true));
        when(naive.take(3, 2)).thenReturn(true);
        mvc.perform(post("/v1/forks/3/take").param("philosopher", "2")).andExpect(status().isOk());
    }
}
