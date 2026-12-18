package cz.aron.transfagent.monitoring;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import org.springframework.stereotype.Component;

/**
 * Where the delivered packages end, kept in memory for the monitoring gauges. A
 * package accepted into {@code data/} is a success; a package or command moved
 * to {@code error/} is a failure. Recorded by {@code StorageService}, which every
 * import moves its input through, whichever thread runs it (file import,
 * commands, PEvA II).
 * <p>
 * A failure streak keeps the time it began and ends with the next accepted
 * package: a single bad package followed by good ones does not alert, packages
 * that keep failing do.
 */
@Component
public class ImportOutcomes {

	private final LongSupplier clock;

	private final AtomicLong lastSuccessMillis = new AtomicLong(WorkerActivity.NEVER);

	/** Start of the current failure streak; {@link WorkerActivity#NEVER} when the last package was accepted. */
	private final AtomicLong failingSinceMillis = new AtomicLong(WorkerActivity.NEVER);

	public ImportOutcomes() {
		this(System::currentTimeMillis);
	}

	ImportOutcomes(LongSupplier clock) {
		this.clock = clock;
	}

	/** A package was accepted into {@code data/}. */
	public void accepted() {
		lastSuccessMillis.set(clock.getAsLong());
		failingSinceMillis.set(WorkerActivity.NEVER);
	}

	/** A package or command was moved to {@code error/}. */
	public void failed() {
		failingSinceMillis.compareAndSet(WorkerActivity.NEVER, clock.getAsLong());
	}

	/** Seconds since packages began to end in {@code error/}; -1 when the last one was accepted. */
	public double failingAgeSeconds() {
		return ageOrNotApplicable(failingSinceMillis.get());
	}

	/** Seconds since a package was last accepted; -1 when none since the start. */
	public double lastSuccessAgeSeconds() {
		return ageOrNotApplicable(lastSuccessMillis.get());
	}

	private double ageOrNotApplicable(long sinceMillis) {
		return sinceMillis == WorkerActivity.NEVER ? TransfagentMonitoringMetrics.NOT_APPLICABLE
				: Math.max(0, (clock.getAsLong() - sinceMillis) / 1000);
	}

}
