package fr.cytech.philo.core.graph;

/**
 * Tâche envoyée à un Worker : la partition {@code partition} = les sommets {@code vertices} et
 * TOUS les arcs incidents à au moins un de ces sommets.
 * Un arc (u,v) entre deux partitions est envoyé aux deux propriétaires, mais chacun ne compte
 * QUE l'extrémité qu'il possède : aucune extrémité n'est comptée deux fois.
 */
public record DegreeTask(String jobId, int partition, int partitions, int[] vertices, int[] src, int[] dst) { }
