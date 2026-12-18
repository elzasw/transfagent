package cz.aron.transfagent.monitoring;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import cz.aron.transfagent.monitoring.TransfagentMonitoringMetrics.FolderBacklog;

/**
 * A package or command waits from when the sampler first saw it - its file times
 * are not used, a copy can keep them - and is forgotten when it is gone.
 */
class FolderBacklogTest {

	private final AtomicLong now = new AtomicLong(1_000_000);

	private final FolderBacklog backlog = new FolderBacklog("test folder", now::get);

	private static final Path A = Path.of("input", "fund", "fund-A");

	private static final Path B = Path.of("input", "fund", "fund-B");

	private void advanceSeconds(long seconds) {
		now.addAndGet(seconds * 1000);
	}

	@Test
	void nothingIsKnownBeforeTheFirstSample() {
		assertThat(backlog.count()).isEqualTo(-1);
		assertThat(backlog.oldestAgeSeconds()).isEqualTo(-1);
	}

	@Test
	void anEmptyFolderHasNoOldestEntry() {
		backlog.sample(List::of);

		assertThat(backlog.count()).isZero();
		assertThat(backlog.oldestAgeSeconds()).isEqualTo(-1);
	}

	@Test
	void theOldestEntryCountsFromWhenItWasFirstSeen() {
		backlog.sample(() -> List.of(A));
		advanceSeconds(60);
		backlog.sample(() -> List.of(A, B));
		advanceSeconds(30);

		assertThat(backlog.count()).isEqualTo(2);
		assertThat(backlog.oldestAgeSeconds()).isEqualTo(90);
	}

	@Test
	void anEntryThatIsGoneIsForgotten() {
		backlog.sample(() -> List.of(A));
		advanceSeconds(60);
		backlog.sample(() -> List.of(B));
		advanceSeconds(10);

		assertThat(backlog.count()).isEqualTo(1);
		assertThat(backlog.oldestAgeSeconds()).isEqualTo(10);

		// a package delivered again under the same name waits anew
		backlog.sample(() -> List.of(A, B));
		advanceSeconds(5);
		assertThat(backlog.oldestAgeSeconds()).isEqualTo(15);
	}

	@Test
	void aFailedListingKeepsTheLastValues() {
		backlog.sample(() -> List.of(A));
		advanceSeconds(60);
		backlog.sample(() -> {
			throw new IOException("disk gone");
		});

		assertThat(backlog.count()).isEqualTo(1);
		assertThat(backlog.oldestAgeSeconds()).isEqualTo(60);
	}

	@Test
	void notApplicableReportsNothing() {
		backlog.sample(() -> List.of(A));
		backlog.notApplicable();

		assertThat(backlog.count()).isEqualTo(-1);
		assertThat(backlog.oldestAgeSeconds()).isEqualTo(-1);
	}

}
