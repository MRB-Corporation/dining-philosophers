package fr.cytech.philo.core.graph;

/**
 * Données d'une partition pour l'accessibilité : pour chaque sommet possédé, sa liste
 * d'adjacence sortante ({@code adjacency[i]} = successeurs de {@code vertices[i]}).
 */
public record PartitionData(String jobId, int partition, int[] vertices, int[][] adjacency) { }
