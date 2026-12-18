package cz.aron.transfagent.service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Service;

import cz.aron.transfagent.config.ConfigAronFileImport;
import cz.aron.transfagent.monitoring.Worker;
import cz.aron.transfagent.monitoring.WorkerActivity;
import cz.aron.transfagent.monitoring.WorkerMonitor;
import cz.aron.transfagent.service.importfromdir.FileHelper;
import cz.aron.transfagent.service.importfromdir.ImportContext;
import cz.aron.transfagent.service.importfromdir.ImportProcessor;

@Service
public class FileImportService implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(FileImportService.class);        

    private final StorageService storageService;

    private final ConfigAronFileImport configAronFileImport;

    private final WorkerMonitor workerMonitor;

    private final WorkerActivity activity;

    List<ImportProcessor> importProcessors = new ArrayList<>();

    private long importInterval = 5000;

    private ThreadStatus status;

    public FileImportService(StorageService storageService, ConfigAronFileImport configAronFileImport,
            WorkerMonitor workerMonitor) throws IOException {
        this.storageService = storageService;
        this.configAronFileImport = configAronFileImport;
        this.workerMonitor = workerMonitor;
        this.activity = workerMonitor.activity(Worker.FILE_IMPORT);
        initDirs();
    }

    /**
     * Inicializace pracovních adresářů
     * 
     * @throws IOException
     */
    private void initDirs() throws IOException {
    	FileHelper.createDirIfNotExists(storageService.getDataPath());
    	FileHelper.createDirIfNotExists(storageService.getErrorPath());
    	FileHelper.createDirIfNotExists(storageService.getDaoPath());
    }

    /**
     * Monitorování vstupního adresáře
     * @param ic 
     * 
     * @throws IOException
     */
    private void importData(ImportContext ic) throws IOException {    	    	
    	for(var importProcessor: importProcessors) {
    	    log.debug("Starting import, processor: {}", importProcessor.getClass().getName());
    	    try (var work = activity.item("import processor " + importProcessor.getClass().getSimpleName())) {
    	        importProcessor.importData(ic);
    	    }
    		log.debug("Final processor state: failed={}, processedItems={}", ic.isFailed(), ic.getNumProcessed());
            if(ic.isFailed()||ic.getNumProcessed()>0) {                
            	return;
            }
    	}
    }
    
    private void logProcessors() {
    	for(var importProcessor: importProcessors) {
    		log.info("Import processor={}, priority={}",importProcessor.getClass(),importProcessor.getPriority());
    	}
    }

    public void run() {
        log.info("Import service is running.");
        logProcessors();
        activity.started();
        
        while (status == ThreadStatus.RUNNING) {
            try {
            	ImportContext ic = new ImportContext();
                importData(ic);
                // a pass through the processors has ended; the outcome of each package is
                // counted where it is moved (StorageService), isFailed() only pauses the import
                activity.progress();
                activity.succeeded();
                if(ic.isFailed()||ic.getNumProcessed()==0) {
                	Thread.sleep(importInterval);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                activity.stopped();
                return;
            } catch (Throwable e) {
                // Throwable: an Error must not end the import without a trace
                activity.failed();
                log.error("Error in import file. ", e);
                try {
					Thread.sleep(importInterval);
				} catch (InterruptedException e1) {
					Thread.currentThread().interrupt();
					activity.stopped();
					return;
				}
            }
        }
        log.info("Import service stopped.");
        activity.stopped();
        status = ThreadStatus.STOPPED;
    }

    @Override
    public void start() {
        if(configAronFileImport.isFileImportDisabled()) {
            status = ThreadStatus.STOPPED;
            return;
        }
        status = ThreadStatus.RUNNING;
        workerMonitor.newThread(Worker.FILE_IMPORT, this::run).start();
    }

    @Override
    public void stop() {
        status = ThreadStatus.STOP_REQUEST;
    }

    @Override
    public boolean isRunning() {
        return status == ThreadStatus.RUNNING;
    }

	public void registerImportProcessor(ImportProcessor importProcessor) {
	    for(int i=0; i<importProcessors.size(); i++) {
	        var p = importProcessors.get(i);
	        if(importProcessor.getPriority()>p.getPriority()) {
	            importProcessors.add(i, importProcessor);
	            return;
	        }		
	    }
	    importProcessors.add(importProcessor);
	}

}
