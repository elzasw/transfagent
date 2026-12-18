package cz.aron.transfagent.monitoring;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.autoconfigure.web.server.LocalManagementPort;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;

/**
 * The endpoints as the agent serves them in production: on a management server of
 * their own bound to 127.0.0.1 (the port {@link ManagementPortListener} resolves),
 * readable without a login, and absent from the server port. Real servers on random
 * ports and a database of its own, so the context the other tests share is not
 * touched.
 * <p>
 * The H2 console the test configuration enables is off here: it is the only test
 * that starts a real server, and the console's servlet resolves the host name when
 * it starts, which fails on a CI runner whose container name is not in DNS.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
		"management.server.port=0",
		"management.server.address=127.0.0.1",
		"spring.h2.console.enabled=false",
		"spring.datasource.url=jdbc:h2:mem:management-server-test;DATABASE_TO_UPPER=false" })
@DirtiesContext
class ManagementServerTest {

	private final HttpClient http = HttpClient.newHttpClient();

	@LocalServerPort
	private int serverPort;

	@LocalManagementPort
	private int managementPort;

	private int status(int port, String path) throws Exception {
		HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build();
		return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
	}

	@Test
	void theEndpointsAreServedWithoutLoginOnTheManagementPort() throws Exception {
		assertThat(managementPort).isNotEqualTo(serverPort);

		assertThat(status(managementPort, "/actuator/health/readiness")).isEqualTo(200);
		assertThat(status(managementPort, "/actuator/prometheus")).isEqualTo(200);
	}

	@Test
	void theServerPortDoesNotServeThem() throws Exception {
		assertThat(status(serverPort, "/actuator/health")).isNotEqualTo(200);
		assertThat(status(serverPort, "/actuator/prometheus")).isNotEqualTo(200);
	}

}
