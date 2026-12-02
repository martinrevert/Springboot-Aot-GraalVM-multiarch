package ar.com.martinrevert.movienotifier.config;

import java.net.http.HttpClient;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class RestClientConfig {

    private static final Logger logger = LoggerFactory.getLogger(RestClientConfig.class);

    /**
     * Creates the shared RestClient used to call external HTTP APIs with explicit connect/read timeouts.
     *
     * @param connectTimeoutMs TCP/TLS connection timeout in milliseconds
     * @param readTimeoutMs HTTP response read timeout in milliseconds
     * @return configured RestClient instance with redirect handling, timeouts, and debug logging interceptor
     */
    @Bean
    public RestClient restClient(
        @Value("${movie.api.connect-timeout-ms:10000}") long connectTimeoutMs,
        @Value("${movie.api.read-timeout-ms:15000}") long readTimeoutMs
    ) {
        HttpClient httpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofMillis(connectTimeoutMs))
            .build();

        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));

        return RestClient.builder()
            .requestFactory(requestFactory)
            .requestInterceptor((request, body, execution) -> {
                logger.debug("Outbound HTTP request: {} {}", request.getMethod(), request.getURI());
                var response = execution.execute(request, body);
                logger.debug(
                    "Outbound HTTP response: status={} contentType={} contentLength={}",
                    response.getStatusCode(),
                    response.getHeaders().getContentType(),
                    response.getHeaders().getContentLength()
                );
                return response;
            })
            .build();
    }
}
