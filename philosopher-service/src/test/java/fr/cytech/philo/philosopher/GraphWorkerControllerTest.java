package fr.cytech.philo.philosopher;

import fr.cytech.philo.core.graph.DegreeResult;
import fr.cytech.philo.core.graph.GraphWorker;
import fr.cytech.philo.philosopher.graph.GraphWorkerController;
import fr.cytech.philo.philosopher.graph.WorkerFaults;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(GraphWorkerController.class)
class GraphWorkerControllerTest {

    private static final String TASK = """
            {"jobId":"j","partition":0,"partitions":2,"vertices":[0,2],"src":[0,2],"dst":[1,2]}""";

    @Autowired
    MockMvc mvc;
    @MockBean
    GraphWorker worker;
    @MockBean
    WorkerFaults faults;

    // Le Worker calcule le degré des sommets qu'il possède
    @Test
    void computesDegreeOfOwnedVertices() throws Exception {
        when(faults.apply()).thenReturn(true);
        when(worker.degree(any())).thenReturn(new DegreeResult("j", 0, new int[]{0, 2}, new int[]{1, 2}, "P1"));
        mvc.perform(post("/graph/worker/degree").contentType(MediaType.APPLICATION_JSON).content(TASK))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.degrees[1]").value(2));
    }

    // Worker déclaré en panne : répond 503 sans faire le calcul
    @Test
    void downWorkerAnswers503WithoutComputing() throws Exception {
        when(faults.down()).thenReturn(true);
        mvc.perform(post("/graph/worker/degree").contentType(MediaType.APPLICATION_JSON).content(TASK))
                .andExpect(status().isServiceUnavailable());
        verify(worker, never()).degree(any());
    }

    // Panne aléatoire injectée : répond 500
    @Test
    void injectedFailureAnswers500() throws Exception {
        when(faults.apply()).thenReturn(false);
        mvc.perform(post("/graph/worker/degree").contentType(MediaType.APPLICATION_JSON).content(TASK))
                .andExpect(status().isInternalServerError());
    }
}
