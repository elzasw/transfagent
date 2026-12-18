package cz.aron.transfagent.monitoring;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.LongSupplier;

import org.springframework.stereotype.Component;

/**
 * The activity of every background worker, for the gauges and the watchdog. Each
 * worker records into its own {@link WorkerActivity} and starts its loop on a
 * thread from {@link #newThread(Worker, Runnable)}, named after the worker so a
 * thread dump shows which worker is stuck.
 */
@Component
public class WorkerMonitor {

	private final Map<Worker, WorkerActivity> activities = new EnumMap<>(Worker.class);

	public WorkerMonitor() {
		this(System::currentTimeMillis);
	}

	WorkerMonitor(LongSupplier clock) {
		for (Worker worker : Worker.values()) {
			activities.put(worker, new WorkerActivity(worker, clock));
		}
	}

	public WorkerActivity activity(Worker worker) {
		return activities.get(worker);
	}

	/** A thread for the worker's loop, named after the worker; the caller starts it. */
	public Thread newThread(Worker worker, Runnable loop) {
		return new Thread(loop, worker.threadName());
	}

	Collection<WorkerActivity> activities() {
		return Collections.unmodifiableCollection(activities.values());
	}

	/** Seconds the longest current item of any worker has been running; -1 when none runs. */
	double longestRunningItemSeconds() {
		return activities.values().stream()
				.mapToDouble(WorkerActivity::currentItemSeconds)
				.max()
				.orElse(TransfagentMonitoringMetrics.NOT_APPLICABLE);
	}

}
