package fr.cytech.philo.monitor;

import fr.cytech.philo.core.event.EventType;
import fr.cytech.philo.core.event.PhilosopherEvent;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(EventController.class)
class EventControllerTest {

    @Autowired
    MockMvc mvc;

    @MockBean
    EventStore store;

    // Un événement envoyé en POST /api/events doit être enregistré dans l'EventStore
    @Test
    void postedEventIsStored() throws Exception {
        mvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON).content("""
                        {"philosopherId":2,"type":"EATING","lamport":42,"wallClock":1000,"forks":[2,3],"mode":"TOKEN"}
                        """))
                .andExpect(status().isAccepted());
        ArgumentCaptor<PhilosopherEvent> captor = ArgumentCaptor.forClass(PhilosopherEvent.class);
        verify(store).add(captor.capture());
        assertThat(captor.getValue().forks()).containsExactly(2, 3);
        assertThat(captor.getValue().type()).isEqualTo(EventType.EATING);
    }

    // GET /api/events renvoie bien l'historique en JSON
    @Test
    void historyIsServed() throws Exception {
        when(store.history(200)).thenReturn(List.of(
                new PhilosopherEvent(0, EventType.HUNGRY, 1, 1, List.of(), "TOKEN")));
        mvc.perform(get("/api/events"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].type").value("HUNGRY"));
    }
}
