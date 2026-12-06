package fr.cytech.philo.core.dining;

import java.util.List;

/** Partie 1 : philosophes gâtés — aucune ressource partagée, tout le monde mange quand il veut. */
public final class SpoiledAcquirer implements ForkAcquirer {

    @Override
    // Aucune fourchette à attendre : on renvoie une liste vide immédiatement
    public List<Integer> acquire() {
        return List.of();
    }

    @Override
    public void release() { }

    @Override
    public String mode() {
        return "SPOILED";
    }
}
