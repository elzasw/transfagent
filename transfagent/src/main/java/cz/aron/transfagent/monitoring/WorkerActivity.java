package cz.aron.transfagent.monitoring;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

/**
 * What one background worker is doing, kept in memory for the monitoring gauges
 * and the watchdog. The worker's own thread records it; the scrape and the
 * watchdog read it from theirs.
 * <ul>
 * <li>{@link #progress()} after each completed item and on each poll that finds
 * nothing to do: the progress age then grows only while the worker is blocked,
 * keeps failing on the same item, or its thread has died (CAM's
 * {@code QueueValidationProcessor}).</li>
 * <li>{@link #succeeded()} / {@link #failed()}: a failure streak keeps the time
 * it began and ends only with a success (Aron2's {@code ImportActivity}).</li>
 * <li>{@link #item(String)} around each item: the watchdog reports an item that
 * takes too long, with the stack of the thread working on it (ELZA's
 * {@code InFlightTaskRegistry}).</li>
 * </ul>
 * A worker that has not started (switched off by the configuration) or that has
 * stopped on request reports -1 everywhere.
 */
public final class WorkerActivity {

	/** A time that never was. */
	static final long NEVER = Long.MIN_VALUE;

	private final Worker worker;

	private final LongSupplier clock;

	/** The thread running the loop; {@code null} until it starts. */
	private volatile Thread thread;

	/** The loop has ended on a stop request. */
	private volatile boolean stopped;

	private volatile long lastProgressMillis = NEVER;

	private volatile long lastSuccessMillis = NEVER;

	/** Start of the current failure streak; {@link #NEVER} when the last attempt succeeded. */
	private final AtomicLong failingSinceMillis = new AtomicLong(NEVER);

	private final AtomicLong itemIds = new AtomicLong();

	private final AtomicReference<Item> currentItem = new AtomicReference<>();

	WorkerActivity(Worker worker, LongSupplier clock) {
		this.worker = worker;
		this.clock = clock;
	}

	public Worker worker() {
		return worker;
	}

	/** Called on the worker's thread when its loop starts. */
	public void started() {
		thread = Thread.currentThread();
		stopped = false;
		lastProgressMillis = clock.getAsLong();
	}

	/**
	 * Called on the worker's thread when its loop ends on a stop request. Not called
	 * when the thread dies: the progress age then keeps growing and the watchdog
	 * reports the dead thread.
	 */
	public void stopped() {
		stopped = true;
		currentItem.set(null);
	}

	/** An item was completed, or a poll found nothing to do. */
	public void progress() {
		lastProgressMillis = clock.getAsLong();
	}

	public void succeeded() {
		lastSuccessMillis = clock.getAsLong();
		failingSinceMillis.set(NEVER);
	}

	public void failed() {
		// a streak keeps the time it began
		failingSinceMillis.compareAndSet(NEVER, clock.getAsLong());
	}

	/**
	 * Marks the start of work on one item; close the returned item when the work
	 * is over: {@code try (var item = activity.item("core_queue_id=5")) { ... }}.
	 *
	 * @param description what the item is, for the watchdog's log entry
	 */
	public Item item(String description) {
		Item item = new Item(itemIds.incrementAndGet(), description, clock.getAsLong());
		currentItem.set(item);
		return item;
	}

	/** The loop has started and has not been stopped on request; a dead thread still counts. */
	boolean isActive() {
		return thread != null && !stopped;
	}

	/** The loop's thread has ended without a stop request. */
	boolean isDead() {
		Thread t = thread;
		return t != null && !stopped && !t.isAlive();
	}

	Thread thread() {
		return thread;
	}

	/** The item worked on now; {@code null} when none. */
	Item currentItem() {
		return isActive() ? currentItem.get() : null;
	}

	/** Seconds since the last progress; -1 when the worker is not active. */
	public double progressAgeSeconds() {
		return isActive() ? ageSeconds(lastProgressMillis) : TransfagentMonitoringMetrics.NOT_APPLICABLE;
	}

	/** Seconds since the current failure streak began; -1 when the last attempt succeeded. */
	public double failingAgeSeconds() {
		long since = failingSinceMillis.get();
		return isActive() && since != NEVER ? ageSeconds(since) : TransfagentMonitoringMetrics.NOT_APPLICABLE;
	}

	/** Seconds since the last success; -1 when none since the start. */
	public double lastSuccessAgeSeconds() {
		long since = lastSuccessMillis;
		return isActive() && since != NEVER ? ageSeconds(since) : TransfagentMonitoringMetrics.NOT_APPLICABLE;
	}

	/** Seconds spent on the current item; -1 when none. */
	public double currentItemSeconds() {
		Item item = currentItem();
		return item != null ? ageSeconds(item.startMillis) : TransfagentMonitoringMetrics.NOT_APPLICABLE;
	}

	private double ageSeconds(long sinceMillis) {
		return Math.max(0, (clock.getAsLong() - sinceMillis) / 1000);
	}

	/** One item a worker works on; closing it ends the work. */
	public final class Item implements AutoCloseable {

		private final long id;

		private final String description;

		private final long startMillis;

		private Item(long id, String description, long startMillis) {
			this.id = id;
			this.description = description;
			this.startMillis = startMillis;
		}

		long id() {
			return id;
		}

		String description() {
			return description;
		}

		long runningSeconds() {
			return Math.max(0, (clock.getAsLong() - startMillis) / 1000);
		}

		@Override
		public void close() {
			currentItem.compareAndSet(this, null);
		}
	}

}
