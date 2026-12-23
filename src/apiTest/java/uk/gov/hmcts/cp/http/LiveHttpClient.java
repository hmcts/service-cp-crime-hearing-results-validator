package uk.gov.hmcts.cp.http;

import java.util.Objects;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * HTTP client for the live API tests, backed by {@link RestClient}. It keeps the one call shape
 * the tests use, {@link #exchange(String, HttpMethod, HttpEntity, Class)}, so the tests read as
 * they did with {@code RestTemplate}, which Spring Framework 7.1 marks for removal.
 *
 * <p>A 4xx answer throws {@code HttpClientErrorException} and a 5xx answer
 * {@code HttpServerErrorException}, as {@code RestTemplate} did, so the tests' status assertions
 * are unchanged.
 */
final class LiveHttpClient {

    private final RestClient restClient;

    /**
     * Uses {@link SimpleClientHttpRequestFactory}, the factory {@code new RestTemplate()} used.
     */
    LiveHttpClient() {
        this(new SimpleClientHttpRequestFactory());
    }

    /**
     * Uses the given request factory, for a test that needs a particular transport.
     *
     * @param requestFactory the factory every request is made with
     */
    LiveHttpClient(final ClientHttpRequestFactory requestFactory) {
        this.restClient = RestClient.builder().requestFactory(requestFactory).build();
    }

    /**
     * Sends {@code entity}'s headers and body, if any, to {@code url} with {@code method} and reads
     * the response body as {@code responseType}.
     *
     * @param url the full request URL
     * @param method the HTTP method
     * @param entity the request headers and optional body
     * @param responseType the type to read the response body as
     * @param <T> the response body type
     * @return the response status, headers and body
     */
    <T> ResponseEntity<T> exchange(final String url, final HttpMethod method,
            final HttpEntity<?> entity, final Class<T> responseType) {
        Objects.requireNonNull(entity, "entity");
        final RestClient.RequestBodySpec request = restClient.method(method)
                .uri(url)
                .headers(headers -> headers.addAll(entity.getHeaders()));
        if (entity.getBody() != null) {
            request.body(entity.getBody());
        }
        return request.retrieve().toEntity(responseType);
    }
}
