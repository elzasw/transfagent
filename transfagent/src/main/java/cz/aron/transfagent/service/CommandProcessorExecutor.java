package cz.aron.transfagent.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Service;

import cz.aron.transfagent.config.ConfigAronFileImport;
import cz.aron.transfagent.monitoring.Worker;
import cz.aron.transfagent.monitoring.WorkerActivity;
import cz.aron.transfagent.monitoring.WorkerMonitor;

@Service
public class CommandProcessorExecutor implements  SmartLifecycle, CommandProcessorContext {
	
	private static final Logger log = LoggerFactory.getLogger(CommandProcessorExecutor.class);
	
	private final StorageService storageService;
	
	private final List<CommandProcessor> commandProcessors;
	
	private final ConfigAronFileImport configAronFileImport;

	private final WorkerMonitor workerMonitor;

	private final WorkerActivity activity;
	
	private ThreadStatus status;

	private long importInterval = 5000;
	
	public CommandProcessorExecutor(StorageService storageService, List<CommandProcessor> commandProcessors,
			ConfigAronFileImport configAronFileImport, WorkerMonitor workerMonitor) {
		this.storageService = storageService;
		this.commandProcessors = commandProcessors;
		this.configAronFileImport = configAronFileImport;
		this.workerMonitor = workerMonitor;
		this.activity = workerMonitor.activity(Worker.COMMANDS);
	}

	private void processCommands() {
		Path commandsPath = storageService.getInputPath().resolve("commands");
		if (Files.isDirectory(commandsPath)) {
			try (Stream<Path> stream = Files.list(commandsPath);) {
				stream.forEach(f -> {
					if (Files.isRegularFile(f)) {
						for (var commandProcessor : commandProcessors) {
							if (f.getFileName().toString().startsWith(commandProcessor.getPrefix())) {
								try (var work = activity.item("command " + f.getFileName())) {
									commandProcessor.processCommand(f, this);
								} catch (CommandProcessorException e) {
									if (e.getResult() == CommandProcessorException.Result.CONTINUE_PROCESSING) {
										// continue processing
									} else {
										throw e;
									}
								}
							}
						}
					}
				});
			} catch (IOException ioEx) {
				log.error("Fail to read commands directory {}", commandsPath, ioEx);
				throw new UncheckedIOException(ioEx);
			}
		}
	}
	
	private void run() {
		log.info("Command processor service is running.");
		activity.started();
        
        while (status == ThreadStatus.RUNNING) {
            try {
            	processCommands();
            	activity.progress();
            	activity.succeeded();
                Thread.sleep(importInterval);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                activity.stopped();
                return;
            } catch (Throwable e) {
                // Throwable: an Error must not end the command processing without a trace
                activity.failed();
                log.error("Error in processing command. ", e);
                try {
					Thread.sleep(importInterval);
				} catch (InterruptedException e1) {
					Thread.currentThread().interrupt();
					activity.stopped();
					return;
				}
            }
        }
        log.info("CommandProcessor service stopped.");
        activity.stopped();
        status = ThreadStatus.STOPPED;		
	}
	
	@Override
	public void start() {
		if (configAronFileImport.isFileImportDisabled()) {
			log.info("Command processor service is disabled.");
			status = ThreadStatus.STOPPED;
			return;
		}
		status = ThreadStatus.RUNNING;
		workerMonitor.newThread(Worker.COMMANDS, this::run).start();
	}

	@Override
	public void stop() {
		status = ThreadStatus.STOP_REQUEST;		
	}

	@Override
	public boolean isRunning() {
		return status == ThreadStatus.RUNNING;
	}
	
}

