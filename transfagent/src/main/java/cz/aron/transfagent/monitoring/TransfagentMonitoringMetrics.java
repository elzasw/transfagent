package cz.aron.transfagent.monitoring;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import cz.aron.transfagent.config.ConfigAronFileImport;
import cz.aron.transfagent.service.StorageService;
import cz.aron.transfagent.service.importfromdir.FileHelper;
import cz.aron.transfagent.service.importfromdir.ImportDirProcessor;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import io.micrometer.core.instrument.binder.jvm.DiskSpaceMetrics;

/**
 * The agent's health gauges, published by Actuator's Prometheus endpoint and
 * reported to CSC by the deployment scripts; the bundle's {@code csc-metrics.json}
 * declares their meaning and default thresholds. The rules are those of Aron2, CAM
 * and ELZA:
 * <ul>
 * <li>Reading a gauge never touches the database or the disk. A sampler on its own
 * thread probes the database, counts the queues and lists the input folders every
 * 30 s, and the gauges read what it stored, so a scrape stays fast while either
 * hangs - and can report it.</li>
 * <li>Ages are in seconds; -1 means there is nothing to measure or the value is not
 * known yet, which no "above" threshold fires on.</li>
 * <li>A name carries its unit and declares no Micrometer base unit: the Prometheus
 * registry would append it again and the series would no longer match the
 * profile.</li>
 * </ul>
 * The main stuck-queue signal is each worker's progress age ({@link WorkerActivity}).
 * Packages and commands waiting in folders are timed from when the sampler first
 * saw them, so a copied package's preserved modification time does not count.
 */
@Component
public class TransfagentMonitoringMetrics implements MeterBinder {

	private static final Logger log = LoggerFactory.getLogger(TransfagentMonitoringMetrics.class);

	/** Reported when there is nothing to measure. */
	public static final double NOT_APPLICABLE = -1d;

	private static final long SAMPLE_INTERVAL_MS = 30_000;

	private static final int DB_PROBE_TIMEOUT_SECONDS = 5;

	/** Prefix of a command file still being written ({@code PublicationReportQueue}). */
	private static final String COMMAND_TMP_PREFIX = "tmp_";

	private final DataSource dataSource;

	private final JdbcTemplate jdbcTemplate;

	private final WorkerMonitor workerMonitor;

	private final ImportOutcomes importOutcomes;

	private final StorageService storageService;

	private final ConfigAronFileImport configAronFileImport;

	/** Resolved by the sampler: the processors pull in most of the application. */
	private final ObjectProvider<ImportDirProcessor> importDirProcessors;

	private final File workDir;

	private final FolderBacklog input = new FolderBacklog("input folders", System::currentTimeMillis);

	private final FolderBacklog commands = new FolderBacklog("commands folder", System::currentTimeMillis);

	/** Epoch millis of the last good database probe; the creation time until then. */
	private volatile long dbLastSuccessMillis = System.currentTimeMillis();

	private boolean dbProbeFailing = false;

	/** The last good count of each queue table; {@code null} before the first. */
	private volatile QueueCounts queueCounts;

	private boolean queueCountsFailing = false;

	private ScheduledExecutorService sampler;

	public TransfagentMonitoringMetrics(DataSource dataSource, JdbcTemplate jdbcTemplate, WorkerMonitor workerMonitor,
			ImportOutcomes importOutcomes, StorageService storageService, ConfigAronFileImport configAronFileImport,
			ObjectProvider<ImportDirProcessor> importDirProcessors, @Value("${aron.workDir}") String workDir) {
		this.dataSource = dataSource;
		this.jdbcTemplate = jdbcTemplate;
		this.workerMonitor = workerMonitor;
		this.importOutcomes = importOutcomes;
		this.storageService = storageService;
		this.configAronFileImport = configAronFileImport;
		this.importDirProcessors = importDirProcessors;
		this.workDir = new File(workDir);
	}

	@Override
	public void bindTo(MeterRegistry registry) {
		// the workers: the progress age is the stuck-queue signal
		gauge(registry, "transfagent.core_queue.progress_age_seconds", m -> m.worker(Worker.CORE_QUEUE).progressAgeSeconds(),
				"Seconds since the core queue sender last delivered an item to the ARON core or found the queue"
						+ " empty; grows while the first item keeps failing, a call hangs or the thread has died;"
						+ " -1 when the sender is off");
		gauge(registry, "transfagent.core_queue.failing_age_seconds", m -> m.worker(Worker.CORE_QUEUE).failingAgeSeconds(),
				"Seconds since sending to the ARON core began to fail; -1 when the last attempt succeeded");
		gauge(registry, "transfagent.dao_send.progress_age_seconds", m -> m.worker(Worker.DAO_SEND).progressAgeSeconds(),
				"Seconds since the DAO sender last delivered a DAO or found none to send; -1 when the sender is off");
		gauge(registry, "transfagent.dao_send.failing_age_seconds", m -> m.worker(Worker.DAO_SEND).failingAgeSeconds(),
				"Seconds since sending DAOs began to fail; -1 when the last attempt succeeded");
		gauge(registry, "transfagent.transform.progress_age_seconds", m -> m.worker(Worker.TRANSFORM).progressAgeSeconds(),
				"Seconds since the transformer last finished a transformation or found none to do");
		gauge(registry, "transfagent.peva.progress_age_seconds", m -> m.worker(Worker.PEVA).progressAgeSeconds(),
				"Seconds since the PEvA II synchronization last finished a pass of its loop; -1 when PEvA II is not"
						+ " configured");
		gauge(registry, "transfagent.peva.failing_age_seconds", m -> m.worker(Worker.PEVA).failingAgeSeconds(),
				"Seconds since the PEvA II synchronization began to fail; -1 when the last one succeeded");
		gauge(registry, "transfagent.peva.last_success_age_seconds", m -> m.worker(Worker.PEVA).lastSuccessAgeSeconds(),
				"Seconds since the PEvA II synchronization last succeeded; -1 when none has since the start");
		gauge(registry, "transfagent.worker.longest_running_item_seconds", m -> m.workerMonitor.longestRunningItemSeconds(),
				"Seconds the longest current item of any worker has been running; -1 when none runs");

		// the delivered packages
		gauge(registry, "transfagent.import.failing_age_seconds", m -> m.importOutcomes.failingAgeSeconds(),
				"Seconds since packages began to end in error/ without one being accepted; -1 when the last one was"
						+ " accepted");
		gauge(registry, "transfagent.import.last_success_age_seconds", m -> m.importOutcomes.lastSuccessAgeSeconds(),
				"Seconds since a package was last accepted into data/; -1 when none has since the start");
		gauge(registry, "transfagent.input.count", m -> m.input.count(),
				"Packages waiting in the input folders; -1 when the file import is off");
		gauge(registry, "transfagent.input.oldest_age_seconds", m -> m.input.oldestAgeSeconds(),
				"Seconds the oldest package has been waiting in the input folders; -1 when none waits or the file"
						+ " import is off");
		gauge(registry, "transfagent.command.count", m -> m.commands.count(), "Files waiting in input/commands");
		gauge(registry, "transfagent.command.oldest_age_seconds", m -> m.commands.oldestAgeSeconds(),
				"Seconds the oldest file has been waiting in input/commands; -1 when none waits");

		// the sampled database
		gauge(registry, "transfagent.db.last_success_age_seconds", TransfagentMonitoringMetrics::dbLastSuccessAgeSeconds,
				"Seconds since a pool connection last passed the database check; grows while the database is"
						+ " unreachable or the pool has no free connection");
		gauge(registry, "transfagent.core_queue.count", m -> m.queueCount(QueueCounts::coreQueue),
				"Items waiting in core_queue to be sent to the ARON core");
		gauge(registry, "transfagent.dao_send.count", m -> m.queueCount(QueueCounts::daoSend),
				"DAOs ready and not yet sent to the ARON core");
		gauge(registry, "transfagent.transform.ready_count", m -> m.queueCount(QueueCounts::transformReady),
				"Transformations waiting to be done");
		gauge(registry, "transfagent.transform.failed_count", m -> m.queueCount(QueueCounts::transformFailed),
				"Transformations that failed for good (files that cannot be transformed)");

		// the working directory holds the input, the data, the DAOs and the tiles
		new DiskSpaceMetrics(workDir).bindTo(registry);
	}

	private void gauge(MeterRegistry registry, String name, ToDoubleFunction<TransfagentMonitoringMetrics> value,
			String description) {
		Gauge.builder(name, this, value).description(description).register(registry);
	}

	private WorkerActivity worker(Worker worker) {
		return workerMonitor.activity(worker);
	}

	/** The sampler has its own thread: no worker or scheduler can stop the probes. */
	@PostConstruct
	void startSampler() {
		sampler = Executors.newSingleThreadScheduledExecutor(runnable -> {
			Thread thread = new Thread(runnable, "ta-monitoring-sampler");
			thread.setDaemon(true);
			return thread;
		});
		sampler.scheduleWithFixedDelay(this::sampleSafely, 0, SAMPLE_INTERVAL_MS, TimeUnit.MILLISECONDS);
	}

	@PreDestroy
	void stopSampler() {
		if (sampler != null) {
			sampler.shutdownNow();
		}
	}

	private void sampleSafely() {
		try {
			sample();
		} catch (Throwable e) {
			// an exception escaping the task would cancel all further runs
			log.error("Monitoring sample failed", e);
		}
	}

	/** Takes one sample of everything that needs the database or the disk. */
	synchronized void sample() {
		probeDatabase();
		countQueues();
		if (configAronFileImport.isFileImportDisabled()) {
			input.notApplicable();
		} else {
			input.sample(this::listInputPackages);
		}
		commands.sample(this::listCommands);
	}

	private void probeDatabase() {
		String failure;
		try (Connection connection = dataSource.getConnection()) {
			failure = connection.isValid(DB_PROBE_TIMEOUT_SECONDS) ? null : "connection is not valid";
		} catch (SQLException | RuntimeException e) {
			failure = String.valueOf(e.getMessage());
		}
		if (failure == null) {
			dbLastSuccessMillis = System.currentTimeMillis();
			if (dbProbeFailing) {
				log.info("Database check succeeded again");
				dbProbeFailing = false;
			}
		} else if (!dbProbeFailing) {
			log.warn("Database check failed: {}", failure);
			dbProbeFailing = true;
		}
	}

	private void countQueues() {
		try {
			long coreQueue = count("SELECT COUNT(*) FROM core_queue");
			long daoSend = count("SELECT COUNT(*) FROM dao WHERE state = 'READY' AND transferred = false");
			long transformReady = count("SELECT COUNT(*) FROM transform WHERE state = 'READY'");
			long transformFailed = count("SELECT COUNT(*) FROM transform WHERE state = 'FAIL'");
			queueCounts = new QueueCounts(coreQueue, daoSend, transformReady, transformFailed);
			if (queueCountsFailing) {
				log.info("Counting the queues succeeded again");
				queueCountsFailing = false;
			}
		} catch (RuntimeException e) {
			// keeps the previous values; a database outage is reported by the database check
			if (!queueCountsFailing) {
				log.warn("Counting the queues failed: {}", e.toString());
				queueCountsFailing = true;
			}
		}
	}

	private long count(String sql) {
		Long count = jdbcTemplate.queryForObject(sql, Long.class);
		return count != null ? count : 0;
	}

	/** The packages the file import will process: the directories in each processor's input folder. */
	private List<Path> listInputPackages() throws IOException {
		List<Path> packages = new ArrayList<>();
		for (ImportDirProcessor processor : importDirProcessors) {
			Path dir = processor.inputDirectory();
			if (Files.isDirectory(dir)) {
				packages.addAll(FileHelper.getOrderedDirectories(dir));
			}
		}
		return packages;
	}

	private List<Path> listCommands() throws IOException {
		Path dir = storageService.getInputPath().resolve("commands");
		if (!Files.isDirectory(dir)) {
			return List.of();
		}
		try (Stream<Path> files = Files.list(dir)) {
			return files.filter(Files::isRegularFile)
					.filter(f -> !f.getFileName().toString().startsWith(COMMAND_TMP_PREFIX))
					.collect(Collectors.toList());
		}
	}

	private double dbLastSuccessAgeSeconds() {
		return Math.max(0, (System.currentTimeMillis() - dbLastSuccessMillis) / 1000);
	}

	private double queueCount(ToDoubleFunction<QueueCounts> count) {
		QueueCounts counts = queueCounts;
		return counts == null ? NOT_APPLICABLE : count.applyAsDouble(counts);
	}

	/** The last good count of each queue table. */
	private static final class QueueCounts {

		private final long coreQueue;

		private final long daoSend;

		private final long transformReady;

		private final long transformFailed;

		QueueCounts(long coreQueue, long daoSend, long transformReady, long transformFailed) {
			this.coreQueue = coreQueue;
			this.daoSend = daoSend;
			this.transformReady = transformReady;
			this.transformFailed = transformFailed;
		}

		double coreQueue() {
			return coreQueue;
		}

		double daoSend() {
			return daoSend;
		}

		double transformReady() {
			return transformReady;
		}

		double transformFailed() {
			return transformFailed;
		}
	}

	/** Lists what waits in a folder; throws when the folder cannot be read. */
	@FunctionalInterface
	interface FolderLister {
		List<Path> list() throws IOException;
	}

	/**
	 * Entries waiting in a folder: their count and how long the oldest has been
	 * there, counted from when the sampler first saw it. Sampled on the sampler's
	 * thread only; read by the gauges from any.
	 */
	static final class FolderBacklog {

		private final String name;

		private final LongSupplier clock;

		/** Entry -> epoch millis the sampler first saw it. */
		private final Map<Path, Long> firstSeen = new HashMap<>();

		/** Count of the last good sample; -1 before the first and when not applicable. */
		private volatile long count = -1;

		/** When the oldest waiting entry was first seen; {@link WorkerActivity#NEVER} when none waits. */
		private volatile long oldestFirstSeenMillis = WorkerActivity.NEVER;

		private boolean failing = false;

		FolderBacklog(String name, LongSupplier clock) {
			this.name = name;
			this.clock = clock;
		}

		void sample(FolderLister lister) {
			List<Path> entries;
			try {
				entries = lister.list();
			} catch (IOException | UncheckedIOException e) {
				// keeps the previous values
				if (!failing) {
					log.warn("Listing the {} failed: {}", name, e.toString());
					failing = true;
				}
				return;
			}
			if (failing) {
				log.info("Listing the {} succeeded again", name);
				failing = false;
			}
			long now = clock.getAsLong();
			Map<Path, Long> current = new HashMap<>();
			long oldest = WorkerActivity.NEVER;
			for (Path entry : entries) {
				long seen = firstSeen.getOrDefault(entry, now);
				current.put(entry, seen);
				if (oldest == WorkerActivity.NEVER || seen < oldest) {
					oldest = seen;
				}
			}
			// entries gone since the last sample are forgotten
			firstSeen.clear();
			firstSeen.putAll(current);
			oldestFirstSeenMillis = oldest;
			count = entries.size();
		}

		void notApplicable() {
			firstSeen.clear();
			oldestFirstSeenMillis = WorkerActivity.NEVER;
			count = -1;
		}

		double count() {
			return count;
		}

		double oldestAgeSeconds() {
			long oldest = oldestFirstSeenMillis;
			if (oldest == WorkerActivity.NEVER) {
				return NOT_APPLICABLE;
			}
			return Math.max(0, (clock.getAsLong() - oldest) / 1000);
		}
	}

}
