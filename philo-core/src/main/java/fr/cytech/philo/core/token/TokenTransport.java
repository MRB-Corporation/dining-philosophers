package fr.cytech.philo.core.token;

/**
 * Couche de communication du protocole. Implémentée en HTTP (RestClient) dans le microservice
 * et en mémoire (avec délais / pertes / partitions) dans les tests de simulation.
 */
public interface TokenTransport {

    void sendRequest(int to, Request request) throws Exception;

    DeliveryStatus sendToken(int to, TokenMessage token);

    void sendRelease(int to, ReleaseMessage release) throws Exception;
}
