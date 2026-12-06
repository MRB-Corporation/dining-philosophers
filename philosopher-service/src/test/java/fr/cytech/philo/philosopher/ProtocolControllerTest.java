package fr.cytech.philo.philosopher;

import fr.cytech.philo.core.token.ReleaseMessage;
import fr.cytech.philo.core.token.Request;
import fr.cytech.philo.core.token.TokenMessage;
import fr.cytech.philo.core.token.TokenNode;
import fr.cytech.philo.philosopher.token.ProtocolController;
import fr.cytech.philo.philosopher.token.ProtocolFaults;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Le contrôleur traduit fidèlement les messages HTTP en appels au protocole (TokenNode mocké). */
@WebMvcTest(ProtocolController.class)
class ProtocolControllerTest {

    @Autowired
    MockMvc mvc;
    @MockBean
    TokenNode node;
    @MockBean
    ProtocolFaults faults;

    // Une demande reçue en HTTP est transmise au TokenNode
    @Test
    void timestampedRequestIsForwardedToProtocol() throws Exception {
        when(faults.admit()).thenReturn(true);
        mvc.perform(post("/protocol/request").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requester\":3,\"seq\":2,\"timestamp\":17,\"forks\":[3,4]}"))
                .andExpect(status().isAccepted());
        verify(node).onRequest(new Request(3, 2, 17, List.of(3, 4)));
    }

    // Un jeton reçu est acquitté par une réponse 200
    @Test
    void tokenIsAcknowledged() throws Exception {
        when(faults.admit()).thenReturn(true);
        mvc.perform(post("/protocol/token").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fork\":4,\"seq\":9,\"from\":4,\"to\":3,\"lamport\":20,\"forRequest\":\"3-2\",\"completed\":{\"1\":5}}"))
                .andExpect(status().isOk());
        verify(node).onToken(argThat((TokenMessage t) -> t.fork() == 4 && t.seq() == 9 && t.completed().get(1) == 5L));
    }

    // Un message RELEASE reçu est transmis au TokenNode
    @Test
    void releaseIsForwarded() throws Exception {
        when(faults.admit()).thenReturn(true);
        mvc.perform(post("/protocol/release").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requester\":1,\"seq\":4,\"lamport\":30}"))
                .andExpect(status().isAccepted());
        verify(node).onRelease(new ReleaseMessage(1, 4, 30));
    }

    // Nœud indisponible (panne simulée) : 503 et le message n'est pas traité
    @Test
    void unavailableNodeRejectsWithoutProcessing() throws Exception {
        when(faults.admit()).thenReturn(false);
        mvc.perform(post("/protocol/token").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fork\":4,\"seq\":9,\"from\":4,\"to\":3,\"lamport\":20,\"forRequest\":\"x\",\"completed\":{}}"))
                .andExpect(status().isServiceUnavailable());
        verify(node, never()).onToken(any());
    }
}
