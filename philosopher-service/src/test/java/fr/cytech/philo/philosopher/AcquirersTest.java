package fr.cytech.philo.philosopher;

import fr.cytech.philo.core.token.ForkAssignment;
import fr.cytech.philo.philosopher.dining.NaiveSupervisorAcquirer;
import fr.cytech.philo.philosopher.dining.PairSupervisorAcquirer;
import fr.cytech.philo.philosopher.dining.SupervisorClient;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AcquirersTest {

    private final SupervisorClient supervisor = mock(SupervisorClient.class);

    // Protocole naïf : demande la gauche puis la droite au superviseur (mock)
    @Test
    void naiveProtocolAsksThenTakesLeftThenRight() throws Exception {
        when(supervisor.isAvailable(anyInt())).thenReturn(true);
        when(supervisor.take(anyInt(), eq(2))).thenReturn(true);
        NaiveSupervisorAcquirer a = new NaiveSupervisorAcquirer(supervisor, 2, 5, 1);
        assertThat(a.acquire()).containsExactly(2, 3);
        InOrder o = inOrder(supervisor);
        o.verify(supervisor).isAvailable(2);
        o.verify(supervisor).take(2, 2);
        o.verify(supervisor).isAvailable(3);
        o.verify(supervisor).take(3, 2);
        a.release();
        o.verify(supervisor).release(3, 2);
        o.verify(supervisor).release(2, 2);
    }

    // Protocole naïf : garde la gauche en attendant la droite (« hold and wait » => interblocage possible)
    @Test
    void naiveProtocolKeepsLeftWhileWaitingForRight() throws Exception {
        // F4 (droite de P4 = F0) est prise : P4 garde F4 et boucle -> condition d'interblocage
        when(supervisor.isAvailable(4)).thenReturn(true);
        when(supervisor.take(4, 4)).thenReturn(true);
        when(supervisor.isAvailable(0)).thenReturn(false, false, false, true);
        when(supervisor.take(0, 4)).thenReturn(true);
        NaiveSupervisorAcquirer a = new NaiveSupervisorAcquirer(supervisor, 4, 5, 1);
        assertThat(a.acquire()).containsExactly(4, 0);
        verify(supervisor, times(4)).isAvailable(0);
        verify(supervisor, times(0)).release(4, 4);       // jamais relâchée pendant l'attente
    }

    // Protocole par paire : réessaie après un refus jusqu'à obtenir les deux fourchettes
    @Test
    void pairProtocolRetriesUntilGranted() throws Exception {
        when(supervisor.acquirePair("locked", 1, 1, 2)).thenReturn(false, false, true);
        PairSupervisorAcquirer a = new PairSupervisorAcquirer(supervisor, "locked", 1, 5, 2);
        assertThat(a.acquire()).isEqualTo(List.of(1, 2));
        verify(supervisor, times(3)).acquirePair("locked", 1, 1, 2);
        a.release();
        a.release();                                       // idempotent
        verify(supervisor, times(1)).releasePair("locked", 1, 1, 2);
        assertThat(a.mode()).isEqualTo("SUPERVISED_LOCKED");
    }

    // Règles d'attribution des fourchettes (voisines / paire aléatoire déterministe)
    @Test
    void forkAssignmentRules() {
        assertThat(ForkAssignment.neighbours().forksFor(4, 5, 1)).containsExactly(4, 0);
        List<Integer> r = ForkAssignment.randomPair(7).forksFor(2, 9, 3);
        assertThat(r).hasSize(2).doesNotHaveDuplicates().allMatch(f -> f >= 0 && f < 9);
        assertThat(ForkAssignment.randomPair(7).forksFor(2, 9, 3)).isEqualTo(r);   // déterministe
    }
}
