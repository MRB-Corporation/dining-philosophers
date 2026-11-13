package fr.cytech.philo.core.graph;

/** Résultat partiel : degré de chaque sommet de la partition. */
public record DegreeResult(String jobId, int partition, int[] vertices, int[] degrees, String workerId) { }
