package cz.aron.transfagent.monitoring;

/**
 * The background workers of the agent: each runs one loop on a thread of its own
 * and drains one queue. The name is the metric prefix
 * ({@code transfagent.<name>.progress_age_seconds}) and the thread name.
 */
public enum Worker {

	/** {@code CoreQueueService}: {@code core_queue} to the ARON core. */
	CORE_QUEUE("core_queue", "ta-core-queue"),

	/** {@code DaoSendService}: {@code dao} rows ready to be sent to the ARON core. */
	DAO_SEND("dao_send", "ta-dao-send"),

	/** {@code TransformExecutor}: {@code transform} rows ready to be transformed. */
	TRANSFORM("transform", "ta-transform"),

	/** {@code FileImportService}: the input folders. */
	FILE_IMPORT("file_import", "ta-file-import"),

	/** {@code CommandProcessorExecutor}: the files in {@code input/commands}. */
	COMMANDS("command", "ta-commands"),

	/** {@code Peva2Import}: the synchronization with PEvA II. */
	PEVA("peva", "ta-peva2");

	private final String metricName;

	private final String threadName;

	Worker(String metricName, String threadName) {
		this.metricName = metricName;
		this.threadName = threadName;
	}

	/** The metric prefix, e.g. {@code transfagent.core_queue}. */
	public String metricPrefix() {
		return "transfagent." + metricName;
	}

	public String threadName() {
		return threadName;
	}

}
