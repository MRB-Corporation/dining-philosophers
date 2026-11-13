package fr.cytech.philo.core.token;

/** Diffusé en fin de repas : la demande {@code requester-seq} est terminée. */
public record ReleaseMessage(int requester, long seq, long lamport) { }
