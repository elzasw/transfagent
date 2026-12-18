package cz.aron.transfagent.monitoring;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

/**
 * The gauges of one worker: the progress age is the stuck-queue signal, a failure
 * streak keeps its start until a success, a switched-off or stopped worker reports
 * -1.
 */
class WorkerActivityTest {

	private final AtomicLong now = new AtomicLong(1_000_000);

	private final WorkerMonitor monitor = new WorkerMonitor(now::get);

	private final WorkerActivity activity = monitor.activity(Worker.CORE_QUEUE);

	private void advanceSeconds(long seconds) {
		now.addAndGet(seconds * 1000);
	}

	@Test
	void aWorkerThatHasNotStartedReportsNothing() {
		assertThat(activity.progressAgeSeconds()).isEqualTo(-1);
		assertThat(activity.failingAgeSeconds()).isEqualTo(-1);
		assertThat(activity.lastSuccessAgeSeconds()).isEqualTo(-1);
		assertThat(activity.currentItemSeconds()).isEqualTo(-1);
	}

	@Test
	void progressAgeGrowsUntilTheNextProgress() {
		activity.started();
		advanceSeconds(40);
		assertThat(activity.progressAgeSeconds()).isEqualTo(40);

		activity.progress();
		advanceSeconds(5);
		assertThat(activity.progressAgeSeconds()).isEqualTo(5);
	}

	@Test
	void aFailureStreakKeepsItsStartUntilASuccess() {
		activity.started();
		activity.failed();
		advanceSeconds(100);
		activity.failed();
		advanceSeconds(20);
		assertThat(activity.failingAgeSeconds()).isEqualTo(120);

		activity.succeeded();
		assertThat(activity.failingAgeSeconds()).isEqualTo(-1);
		advanceSeconds(7);
		assertThat(activity.lastSuccessAgeSeconds()).isEqualTo(7);
	}

	@Test
	void aWorkerStoppedOnRequestReportsNothing() {
		activity.started();
		activity.failed();
		advanceSeconds(10);
		activity.stopped();

		assertThat(activity.progressAgeSeconds()).isEqualTo(-1);
		assertThat(activity.failingAgeSeconds()).isEqualTo(-1);
		assertThat(activity.isDead()).isFalse();
	}

	@Test
	void anItemRunsUntilItIsClosed() {
		activity.started();
		try (var item = activity.item("core_queue_id=5")) {
			advanceSeconds(30);
			assertThat(activity.currentItemSeconds()).isEqualTo(30);
			assertThat(monitor.longestRunningItemSeconds()).isEqualTo(30);
		}
		assertThat(activity.currentItemSeconds()).isEqualTo(-1);
		assertThat(monitor.longestRunningItemSeconds()).isEqualTo(-1);
	}

	@Test
	void longestRunningItemIsTheMaximumOverTheWorkers() {
		WorkerActivity other = monitor.activity(Worker.DAO_SEND);
		activity.started();
		other.started();
		try (var first = activity.item("core_queue_id=5")) {
			advanceSeconds(50);
			try (var second = other.item("dao_id=7")) {
				advanceSeconds(10);
				assertThat(monitor.longestRunningItemSeconds()).isEqualTo(60);
			}
		}
	}

	@Test
	void aThreadThatEndsWithoutAStopRequestIsDead() throws InterruptedException {
		Thread thread = monitor.newThread(Worker.CORE_QUEUE, activity::started);
		assertThat(thread.getName()).isEqualTo("ta-core-queue");
		thread.start();
		thread.join();

		assertThat(activity.isDead()).isTrue();
		// the queue is not processed any more: the age keeps growing
		advanceSeconds(3600);
		assertThat(activity.progressAgeSeconds()).isEqualTo(3600);
	}

	@Test
	void importFailuresCountFromTheFirstUntilAPackageIsAccepted() {
		ImportOutcomes outcomes = new ImportOutcomes(now::get);
		assertThat(outcomes.failingAgeSeconds()).isEqualTo(-1);
		assertThat(outcomes.lastSuccessAgeSeconds()).isEqualTo(-1);

		outcomes.failed();
		advanceSeconds(300);
		outcomes.failed();
		assertThat(outcomes.failingAgeSeconds()).isEqualTo(300);

		outcomes.accepted();
		advanceSeconds(2);
		assertThat(outcomes.failingAgeSeconds()).isEqualTo(-1);
		assertThat(outcomes.lastSuccessAgeSeconds()).isEqualTo(2);
	}

}
