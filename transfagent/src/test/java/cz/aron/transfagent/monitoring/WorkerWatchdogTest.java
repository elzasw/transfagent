package cz.aron.transfagent.monitoring;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

/**
 * The watchdog says once where a worker is stuck, with its thread's stack, and once
 * that a worker's thread has ended.
 */
class WorkerWatchdogTest {

	private final AtomicLong now = new AtomicLong(1_000_000);

	private final WorkerMonitor monitor = new WorkerMonitor(now::get);

	private final WorkerWatchdog watchdog = new WorkerWatchdog(monitor, 1800);

	private void advanceSeconds(long seconds) {
		now.addAndGet(seconds * 1000);
	}

	@Test
	void anItemOverTheThresholdIsReportedOnceWithTheStack() throws InterruptedException {
		WorkerActivity activity = monitor.activity(Worker.DAO_SEND);
		CountDownLatch working = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		Thread thread = monitor.newThread(Worker.DAO_SEND, () -> {
			activity.started();
			try (var item = activity.item("dao_id=42")) {
				working.countDown();
				release.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			activity.stopped();
		});
		thread.start();
		try {
			working.await();

			advanceSeconds(1799);
			assertThat(watchdog.check()).isEmpty();

			advanceSeconds(1);
			var messages = watchdog.check();
			assertThat(messages).hasSize(1);
			assertThat(messages.get(0)).contains("DAO_SEND", "STUCK", "dao_id=42", "ta-dao-send",
					"CountDownLatch.await");

			advanceSeconds(600);
			assertThat(watchdog.check()).as("reported once").isEmpty();
		} finally {
			release.countDown();
			thread.join();
		}
		assertThat(watchdog.check()).isEmpty();
	}

	@Test
	void aThreadThatHasEndedIsReportedOnce() throws InterruptedException {
		WorkerActivity activity = monitor.activity(Worker.TRANSFORM);
		Thread thread = monitor.newThread(Worker.TRANSFORM, activity::started);
		thread.start();
		thread.join();

		var messages = watchdog.check();
		assertThat(messages).hasSize(1);
		assertThat(messages.get(0)).contains("TRANSFORM", "ta-transform", "ended without a stop request");
		assertThat(watchdog.check()).as("reported once").isEmpty();
	}

	@Test
	void workersThatAreOffOrStoppedAreNotReported() throws InterruptedException {
		WorkerActivity activity = monitor.activity(Worker.PEVA);
		Thread thread = monitor.newThread(Worker.PEVA, () -> {
			activity.started();
			activity.stopped();
		});
		thread.start();
		thread.join();

		assertThat(watchdog.check()).isEmpty();
	}

}
