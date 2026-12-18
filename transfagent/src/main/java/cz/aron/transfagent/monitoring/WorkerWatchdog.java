package cz.aron.transfagent.monitoring;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Says in the log where a worker is stuck (ELZA's {@code SchedulerWatchdog}). Every
 * 60 s, on a thread of its own, it looks at each worker:
 * <ul>
 * <li>an item running longer than {@code monitoring.stuck-threshold-seconds}
 * (default 1800) is logged once, as a WARN with the item and the current stack of
 * the worker's thread: a hung call shows where it waits;</li>
 * <li>a worker whose thread has ended without a stop request is logged once, as an
 * ERROR: its queue is no longer processed until the agent is restarted.</li>
 * </ul>
 * The gauges alert; this tells the operator what to look at.
 */
@Component
public class WorkerWatchdog {

	private static final Logger log = LoggerFactory.getLogger(WorkerWatchdog.class);

	private static final long CHECK_INTERVAL_SECONDS = 60;

	private final WorkerMonitor workerMonitor;

	private final long stuckThresholdSeconds;

	/** Items already reported as stuck, so each stuck item is logged once. */
	private final Set<Long> reportedItems = new HashSet<>();

	/** Workers already reported as dead. */
	private final Set<Worker> reportedDead = new HashSet<>();

	private ScheduledExecutorService executor;

	public WorkerWatchdog(WorkerMonitor workerMonitor,
			@Value("${monitoring.stuck-threshold-seconds:1800}") long stuckThresholdSeconds) {
		this.workerMonitor = workerMonitor;
		this.stuckThresholdSeconds = stuckThresholdSeconds;
	}

	@PostConstruct
	void start() {
		executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
			Thread thread = new Thread(runnable, "ta-watchdog");
			thread.setDaemon(true);
			return thread;
		});
		executor.scheduleWithFixedDelay(this::checkSafely, CHECK_INTERVAL_SECONDS, CHECK_INTERVAL_SECONDS,
				TimeUnit.SECONDS);
	}

	@PreDestroy
	void stop() {
		if (executor != null) {
			executor.shutdownNow();
		}
	}

	private void checkSafely() {
		try {
			check();
		} catch (Throwable e) {
			// an exception escaping the task would cancel all further runs
			log.error("Worker watchdog check failed", e);
		}
	}

	/**
	 * Logs what is newly stuck or dead.
	 *
	 * @return the messages logged, for the tests
	 */
	synchronized List<String> check() {
		List<String> messages = new ArrayList<>();
		Set<Long> currentItems = new HashSet<>();
		for (WorkerActivity activity : workerMonitor.activities()) {
			Worker worker = activity.worker();
			if (activity.isDead()) {
				if (reportedDead.add(worker)) {
					String message = String.format("Worker %s (thread %s) has ended without a stop request;"
							+ " its queue is not processed until the agent is restarted", worker,
							worker.threadName());
					log.error(message);
					messages.add(message);
				}
				continue;
			}
			reportedDead.remove(worker);
			WorkerActivity.Item item = activity.currentItem();
			if (item == null) {
				continue;
			}
			currentItems.add(item.id());
			long runningSeconds = item.runningSeconds();
			if (runningSeconds >= stuckThresholdSeconds && reportedItems.add(item.id())) {
				Thread thread = activity.thread();
				String message = String.format("Worker %s appears STUCK for %d s on %s (thread %s). Current stack:%n%s",
						worker, runningSeconds, item.description(), worker.threadName(), stackTrace(thread));
				log.warn(message);
				messages.add(message);
			}
		}
		// forget items that have finished, so the set stays small
		reportedItems.retainAll(currentItems);
		return messages;
	}

	private static String stackTrace(Thread thread) {
		if (thread == null) {
			return "";
		}
		StringBuilder sb = new StringBuilder();
		for (StackTraceElement element : thread.getStackTrace()) {
			sb.append("\tat ").append(element).append(System.lineSeparator());
		}
		return sb.toString();
	}

}
