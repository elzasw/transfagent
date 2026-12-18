package cz.aron.transfagent.peva;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.Base64;

import javax.xml.datatype.DatatypeConfigurationException;
import javax.xml.datatype.DatatypeConstants;
import javax.xml.datatype.DatatypeFactory;
import javax.xml.datatype.XMLGregorianCalendar;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionTemplate;

import cz.aron.transfagent.config.ConfigPeva2;
import cz.aron.transfagent.domain.Property;
import cz.aron.transfagent.repository.PropertyRepository;
import cz.aron.transfagent.service.StorageService;
import cz.aron.transfagent.service.importfromdir.ImportContext;

public abstract class Peva2Downloader {

	private static final Logger log = LoggerFactory.getLogger(Peva2Downloader.class);

	/**
	 * Hodnota SEARCH_AFTER, ktera znamena preskoceni vsech existujicich zaznamu
	 * agendy (ulozi se kurzor posledniho zaznamu).
	 */
	public static final String SKIP_VALUE = "skip";

	private final String updateAfterPropertyName;

	private final String searchAfterPropertyName;

	protected final PEvA2Connection peva2;

	protected final PropertyRepository propertyRepository;

	protected final ConfigPeva2 config;

	protected final TransactionTemplate tt;

	protected final StorageService storageService;
	
	private final boolean active;
	
	protected boolean storeState = true;

	public Peva2Downloader(String agendaName, PEvA2Connection peva2, PropertyRepository propertyRepository, ConfigPeva2 config,
			TransactionTemplate tt, StorageService storageService, boolean active) {
		this.peva2 = peva2;
		this.propertyRepository = propertyRepository;
		this.config = config;
		this.tt = tt;
		this.storageService = storageService;
		this.active = active;
		if (peva2.isMainConnection()) {
		    updateAfterPropertyName = "PEVA2_" + agendaName + "_UPDATE_AFTER";
		    searchAfterPropertyName = "PEVA2_" + agendaName + "_SEARCH_AFTER";
		} else {
		    updateAfterPropertyName = "PEVA2_" + agendaName + "_" + peva2.getInstitutionId() + "_UPDATE_AFTER";
            searchAfterPropertyName = "PEVA2_" + agendaName + "_" + peva2.getInstitutionId() + "_SEARCH_AFTER";
		}
	}

	public void importDataInternal(ImportContext ic, Peva2CodeListProvider codeListProvider) {

		var updateAfterProp = propertyRepository.findByName(updateAfterPropertyName);
		var searchAfterProp = propertyRepository.findByName(searchAfterPropertyName);

		final OffsetDateTime nowTime = OffsetDateTime.now();

		XMLGregorianCalendar od = null;
		if (updateAfterProp != null && StringUtils.isNotBlank(updateAfterProp.getValue())) {
			try {
				od = DatatypeFactory.newInstance().newXMLGregorianCalendar(updateAfterProp.getValue());
				// chyba v PEvA2, pokud je zadana casova zona, tak je updatedAfter ignorovano
				od.setTimezone(DatatypeConstants.FIELD_UNDEFINED);
			} catch (DatatypeConfigurationException e) {
				throw new IllegalStateException();
			}
		}

		String searchAfter = searchAfterProp != null && StringUtils.isNotBlank(searchAfterProp.getValue())
				? searchAfterProp.getValue()
				: null;

		if (isSkip(searchAfter)) {
			if (!supportsSkip()) {
				log.error(
						"{}: value '{}' of property {} is not supported for this agenda or with peva2.newStateChecking=false, agenda is not synchronized. Set the value to '' to download all records.",
						getName(), searchAfter, searchAfterPropertyName);
				return;
			}
			skipToEnd();
		} else if (synchronizeAgenda(od, 0L, searchAfter, codeListProvider) > 0) {
			// TODO reportovat realnou hodnotu
			ic.addProcessed();
		}

		if (storeState) {			
			// clear update after
			// store search after			
			if (config.isNewStatechecking()) {
				tt.execute(t -> {
					// preserve searchafter
					// clear update after
					var ua = propertyRepository.findByName(updateAfterPropertyName);
					if (ua != null) {						
						ua.setValue("");
						propertyRepository.save(ua);
					}					
					return null;
				});							
			} else {				
				// clear search after
				// store update after
				tt.execute(t -> {
					var sa = propertyRepository.findByName(searchAfterPropertyName);
					if (sa != null) {
						sa.setValue("");
						propertyRepository.save(sa);
					}
					var ua = propertyRepository.findByName(updateAfterPropertyName);
					if (ua == null) {
						ua = new Property();
						ua.setName(updateAfterPropertyName);
					}
					// posunu zpet o offset, do PEvA neprenesu zonu a databaze ji asi interne
					// pouziva
					var offsetSeconds = ZonedDateTime.now().getOffset().getTotalSeconds();
					var newRun = nowTime.minusSeconds(offsetSeconds);
					ua.setValue(newRun.toString());
					propertyRepository.save(ua);
					return null;
				});			
			}
		}

	}

	static boolean isSkip(String searchAfter) {
		return searchAfter != null && SKIP_VALUE.equalsIgnoreCase(searchAfter.trim());
	}

	/**
	 * Preskoci vsechny existujici zaznamy agendy, ulozi kurzor posledniho zaznamu.
	 * Pro prazdnou agendu ulozi prazdny kurzor.
	 */
	private void skipToEnd() {
		String lastSearchAfter = findLastSearchAfter();
		storeSearchAfter(lastSearchAfter != null ? lastSearchAfter : "");
		log.info("{}: all records skipped, stored {}={} ({})", getName(), searchAfterPropertyName,
				lastSearchAfter != null ? lastSearchAfter : "", decodeSearchAfter(lastSearchAfter));
	}

	/**
	 * Dekoduje kurzor pouze pro zapis do logu.
	 */
	static String decodeSearchAfter(String searchAfter) {
		if (StringUtils.isBlank(searchAfter)) {
			return "empty agenda";
		}
		try {
			return new String(Base64.getDecoder().decode(searchAfter.trim()), StandardCharsets.UTF_8);
		} catch (IllegalArgumentException e) {
			return "not base64";
		}
	}

	/**
	 * Agenda podporuje preskoceni existujicich zaznamu (SEARCH_AFTER = skip).
	 * @return true podporuje, implementovano {@link #findLastSearchAfter()}
	 */
	protected boolean supportsSkip() {
		return false;
	}

	/**
	 * Vrati kurzor posledniho (nejnovejsiho) zaznamu agendy. Dotaz musi mit stejne
	 * includes a razeni podle updated jako dotaz v synchronizeAgenda, pouze sestupne
	 * a s velikosti 1.
	 * @return kurzor, null pro prazdnou agendu
	 */
	protected String findLastSearchAfter() {
		throw new UnsupportedOperationException("Skip is not supported by " + getName());
	}

	protected void storeSearchAfter(String searchAfter) {
		String searchAfterFinal = searchAfter;
		tt.execute(t -> {
			var sa = propertyRepository.findByName(searchAfterPropertyName);
			if (sa != null) {
				sa.setValue(searchAfterFinal != null ? searchAfterFinal : "");
			} else {
				sa = new Property();
				sa.setName(searchAfterPropertyName);
				sa.setValue(searchAfterFinal);
			}
			propertyRepository.save(sa);
			return null;
		});
	}

	protected abstract int synchronizeAgenda(XMLGregorianCalendar updateAfter, long eventId, String searchAfterInitial,
			Peva2CodeListProvider codeListProvider);

	/**
	 * Process command described by file
	 * @param path path co command file
	 * @param codeListProvider ciselniky
	 * @return true command processed, false not interested on this command file
	 * 
	 * Command file will be deleted when return true
	 * 
	 */
	protected boolean processCommand(Path path, Peva2CodeListProvider codeListProvider) {
		// by default command is not processed
		return false;
	}

	/**
	 * Update agendas when true. Process commands only otherwise. 
	 * @return true active, false not active
	 */
	protected boolean isActive() {
		return active;
	}
	
	/**
	 * Return downloader name. Overwrite when name is instance dependent.
	 * @return String
	 */
	protected String getName() {
	    return this.getClass().getName();
	}
	
	public static void main(String [] args) {
		
		
		System.out.println(""+ZonedDateTime.now().getOffset().getTotalSeconds());
		
		var odt = OffsetDateTime.now();
		var ldt = LocalDateTime.now();
		var zdt = ZonedDateTime.now();
		
		System.out.println(""+odt);
		System.out.println(""+ldt);
		System.out.println(""+zdt);
		
		parse(""+odt);
		parse(""+ldt);
		parse(""+zdt);
	}
	
	private static void parse(String str) {
		try {
			var tmp = DatatypeFactory.newInstance().newXMLGregorianCalendar(str);
			// chyba v PEvA2, pokud je zadana casova zona, tak je updatedAfter ignorovano
			tmp.setTimezone(DatatypeConstants.FIELD_UNDEFINED);
			System.out.println(""+str+" -> "+tmp);
		} catch (DatatypeConfigurationException e) {
			System.out.println("Fail to parse "+str);
		}
	}
	
}
