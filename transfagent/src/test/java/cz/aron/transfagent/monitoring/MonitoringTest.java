package cz.aron.transfagent.monitoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;

import javax.servlet.Filter;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import cz.aron.transfagent.config.ConfigAronFileImport;
import cz.aron.transfagent.service.StorageService;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * What the deployment scripts read: the readiness group behind their HEALTH_URL, and
 * the Prometheus series the shipped {@code csc-metrics.json} selects. In the suite
 * Actuator stays on the server port - {@link ManagementPortListener} is registered by
 * {@code Application.main} only - and the context is the one the other tests share.
 */
@SpringBootTest
class MonitoringTest {

	/** The profile the bundle ships; its series names are the contract with CSC. */
	private static final Path METRICS_PROFILE = Path.of("../bundle/src/assembly/content/csc-metrics.json");

	private static final ObjectMapper objectMapper = new ObjectMapper();

	@Autowired
	private WebApplicationContext context;

	@Autowired
	private TransfagentMonitoringMetrics metrics;

	@Autowired
	private MeterRegistry meterRegistry;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private StorageService storageService;

	@Autowired
	private ConfigAronFileImport configAronFileImport;

	private MockMvc mvc;

	@BeforeEach
	void setUpMockMvc() {
		// with the security filters, as the deployment scripts meet them
		mvc = MockMvcBuilders.webAppContextSetup(context)
				.addFilters(context.getBean("springSecurityFilterChain", Filter.class))
				.build();
	}

	private MockHttpServletResponse request(String path) throws Exception {
		return mvc.perform(get(path)).andReturn().getResponse();
	}

	private double gauge(String name) {
		return meterRegistry.get(name).gauge().value();
	}

	@Test
	void readinessCoversTheStartupTheDatabaseAndTheDisk() throws Exception {
		var response = request("/actuator/health/readiness");

		assertThat(response.getStatus()).isEqualTo(200);
		JsonNode components = objectMapper.readTree(response.getContentAsString()).path("components");
		assertThat(components.fieldNames()).toIterable()
				.containsExactlyInAnyOrder("readinessState", "db", "diskSpace");
		assertThat(components.findValuesAsText("status")).containsOnly("UP");
	}

	@Test
	void theEndpointsNeedNoLoginButTheRestOfTheAgentStaysLocked() throws Exception {
		assertThat(request("/actuator/health").getStatus()).isEqualTo(200);
		assertThat(request("/actuator/prometheus").getStatus()).isEqualTo(200);

		// without the UI everything else still needs a login, as before the endpoints
		// existed: a challenge or a redirect to the login form, never the resource
		assertThat(request("/").getStatus()).isIn(401, 302);
		assertThat(request("/ws/ApuTransformManager").getStatus()).isIn(401, 302);
	}

	@Test
	void onlyHealthAndPrometheusAreExposed() throws Exception {
		assertThat(request("/actuator/env").getStatus()).isNotEqualTo(200);
		assertThat(request("/actuator/beans").getStatus()).isNotEqualTo(200);
	}

	static Stream<Arguments> profileMetrics() {
		List<Arguments> metrics = new ArrayList<>();
		for (JsonNode metric : readProfile().path("metrics")) {
			JsonNode source = metric.path("source");
			Map<String, String> labels = new TreeMap<>();
			source.path("labels").fields()
					.forEachRemaining(label -> labels.put(label.getKey(), label.getValue().asText()));
			metrics.add(Arguments.of(metric.path("key").asText(), source.path("metric").asText(), labels));
		}
		return metrics.stream();
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profileMetrics")
	void everyMetricOfTheProfileIsPublished(String key, String series, Map<String, String> labels) throws Exception {
		String scrape = request("/actuator/prometheus").getContentAsString();

		assertThat(scrape.lines()
				.filter(line -> line.startsWith(series + "{") || line.startsWith(series + " "))
				.filter(line -> labels.entrySet().stream()
						.allMatch(label -> line.contains(label.getKey() + "=\"" + label.getValue() + "\""))))
				.as("a sample of %s%s for %s", series, labels, key)
				.isNotEmpty();
	}

	@Test
	void profileKeysAreUniqueAndEveryMonitoredMetricHasAThreshold() {
		List<String> keys = new ArrayList<>();
		for (JsonNode metric : readProfile().path("metrics")) {
			String key = metric.path("key").asText();
			keys.add(key);
			assertThat(metric.path("name").has("cs")).as("Czech name of %s", key).isTrue();
			assertThat(metric.path("description").has("cs")).as("Czech description of %s", key).isTrue();
			if (metric.path("monitored").asBoolean()) {
				assertThat(metric.has("threshold")).as(key).isTrue();
			}
		}
		assertThat(keys).doesNotHaveDuplicates();
	}

	@Test
	void theDatabaseCheckSucceeds() {
		metrics.sample();

		assertThat(gauge("transfagent.db.last_success_age_seconds")).isBetween(0d, 5d);
	}

	@Test
	void transformationsAreCountedByState() {
		metrics.sample();
		double ready = gauge("transfagent.transform.ready_count");
		double failed = gauge("transfagent.transform.failed_count");
		UUID dao = UUID.randomUUID();
		insertTransform(dao, "READY");
		insertTransform(dao, "READY");
		insertTransform(dao, "FAIL");
		insertTransform(dao, "TRANSFORMED");
		try {
			metrics.sample();

			assertThat(gauge("transfagent.transform.ready_count")).isEqualTo(ready + 2);
			assertThat(gauge("transfagent.transform.failed_count")).isEqualTo(failed + 1);
		} finally {
			jdbcTemplate.update("DELETE FROM transform WHERE dao_uuid = ?", dao);
		}
	}

	private void insertTransform(UUID dao, String state) {
		jdbcTemplate.update("INSERT INTO transform(dao_uuid, file_uuid, file, state, type) VALUES (?, ?, ?, ?, ?)", dao,
				UUID.randomUUID(), "image.jpg", state, "dzi");
	}

	@Test
	void commandsAreCountedWithoutTheFilesStillBeingWritten() throws IOException {
		Path commands = storageService.getInputPath().resolve("commands");
		Files.createDirectories(commands);
		metrics.sample();
		double before = gauge("transfagent.command.count");
		Path command = commands.resolve("monitoring-test-" + UUID.randomUUID());
		Path beingWritten = commands.resolve("tmp_monitoring-test-" + UUID.randomUUID());
		Files.writeString(command, "x");
		Files.writeString(beingWritten, "x");
		try {
			metrics.sample();

			assertThat(gauge("transfagent.command.count")).isEqualTo(before + 1);
			assertThat(gauge("transfagent.command.oldest_age_seconds")).isGreaterThanOrEqualTo(0);
		} finally {
			Files.deleteIfExists(command);
			Files.deleteIfExists(beingWritten);
		}
	}

	@Test
	void theInputFoldersAreNotWatchedWhileTheFileImportIsOff() {
		assertThat(configAronFileImport.isFileImportDisabled()).as("the suite runs without the file import").isTrue();

		metrics.sample();

		assertThat(gauge("transfagent.input.count")).isEqualTo(-1);
		assertThat(gauge("transfagent.input.oldest_age_seconds")).isEqualTo(-1);
	}

	@Test
	void aRejectedPackageStartsTheFailureStreakAndAnAcceptedOneEndsIt() throws IOException {
		// next to the data folder: moving a folder to another file system would fail
		Path tmp = Files.createDirectories(Path.of("target", "monitoring-test-" + UUID.randomUUID()));
		Path rejected = Files.createDirectory(tmp.resolve("rejected-" + UUID.randomUUID()));
		Path accepted = Files.createDirectory(tmp.resolve("accepted-" + UUID.randomUUID()));
		Path movedToError = null;
		Path movedToData = null;
		try {
			movedToError = storageService.moveToErrorDir(rejected);
			assertThat(gauge("transfagent.import.failing_age_seconds")).isGreaterThanOrEqualTo(0);

			movedToData = storageService.moveToDataDir(accepted);
			assertThat(gauge("transfagent.import.failing_age_seconds")).isEqualTo(-1);
			assertThat(gauge("transfagent.import.last_success_age_seconds")).isBetween(0d, 5d);
		} finally {
			// the moves return the path relative to the data folder
			if (movedToError != null) {
				FileUtils.deleteDirectory(storageService.getDataPath().resolve(movedToError).toFile());
			}
			if (movedToData != null) {
				FileUtils.deleteDirectory(storageService.getDataPath().resolve(movedToData).toFile());
			}
			FileUtils.deleteDirectory(tmp.toFile());
		}
	}

	private static JsonNode readProfile() {
		try {
			return objectMapper.readTree(METRICS_PROFILE.toFile());
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

}
