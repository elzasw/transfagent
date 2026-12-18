package cz.aron.transfagent.monitoring;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.HashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Gives the management (Actuator) server a port of its own, bound to the loopback
 * interface, before the application context starts. The monitoring endpoints serve
 * the deployment scripts on the same host and never share the port that serves the
 * SOAP interface and the administration UI. Taken over from Aron2 and ELZA.
 * <p>
 * {@code management.server.port} not set: the first free port from
 * {@code server.port + 1} up to {@code server.port + 10} (8089 with the default
 * 8088), logged; none free stops the startup. Set: used as it is; equal to
 * {@code server.port}, or taken, stops the startup. {@code -1} switches the
 * endpoints off. {@code management.server.address} defaults to {@value #LOOPBACK}.
 * <p>
 * Registered by {@link cz.aron.transfagent.Application#main} only, so the test suite
 * keeps Actuator on the server port it already has.
 */
public class ManagementPortListener implements ApplicationListener<ApplicationEnvironmentPreparedEvent> {

	private static final Logger log = LoggerFactory.getLogger(ManagementPortListener.class);

	static final String SERVER_PORT = "server.port";
	static final String MANAGEMENT_PORT = "management.server.port";
	static final String MANAGEMENT_ADDRESS = "management.server.address";
	static final String LOOPBACK = "127.0.0.1";
	static final String PROPERTY_SOURCE_NAME = "transfagentManagementServer";

	static final int DEFAULT_SERVER_PORT = 8080;
	static final int MAX_PORT_OFFSET = 10;

	/** Whether a port can be bound on an address; a seam for the unit test. */
	@FunctionalInterface
	interface PortCheck {
		boolean isFree(String address, int port);
	}

	@Override
	public void onApplicationEvent(ApplicationEnvironmentPreparedEvent event) {
		resolve(event.getEnvironment(), ManagementPortListener::isFree);
	}

	static void resolve(ConfigurableEnvironment env, PortCheck portCheck) {
		Integer configuredPort = env.getProperty(MANAGEMENT_PORT, Integer.class);
		if (configuredPort != null && configuredPort < 0) {
			return; // -1 = endpoints off; Spring needs nothing more
		}
		int serverPort = env.getProperty(SERVER_PORT, Integer.class, DEFAULT_SERVER_PORT);
		String address = env.getProperty(MANAGEMENT_ADDRESS, LOOPBACK);

		Map<String, Object> resolved = new HashMap<>();
		// the lowest-precedence source: a configured address wins
		resolved.put(MANAGEMENT_ADDRESS, LOOPBACK);
		if (configuredPort == null) {
			int port = serverPort <= 0 ? 0 : findFreePort(serverPort, address, portCheck);
			resolved.put(MANAGEMENT_PORT, port);
			if (port > 0) {
				log.info("Management (actuator) port is not configured ({}), using {} on {}", MANAGEMENT_PORT, port,
						address);
			}
		} else {
			checkConfiguredPort(configuredPort, serverPort, address, portCheck);
		}
		env.getPropertySources().addLast(new MapPropertySource(PROPERTY_SOURCE_NAME, resolved));
	}

	private static int findFreePort(int serverPort, String address, PortCheck portCheck) {
		int lastPort = Math.min(serverPort + MAX_PORT_OFFSET, 65535);
		for (int port = serverPort + 1; port <= lastPort; port++) {
			if (portCheck.isFree(address, port)) {
				return port;
			}
			log.info("Port {} is in use, trying the next one for the management (actuator) server", port);
		}
		throw new IllegalStateException("No free port for the management (actuator) server in the range "
				+ (serverPort + 1) + "-" + lastPort + ". Set " + MANAGEMENT_PORT
				+ " to a free port, or -1 to switch the management endpoints off.");
	}

	private static void checkConfiguredPort(int port, int serverPort, String address, PortCheck portCheck) {
		if (port == 0) {
			return; // a random port cannot collide
		}
		if (port == serverPort) {
			throw new IllegalStateException(MANAGEMENT_PORT + "=" + port + " equals " + SERVER_PORT
					+ ": the monitoring endpoints must not share the port of the SOAP interface and the UI."
					+ " Set a different port, or -1 to switch them off.");
		}
		if (!portCheck.isFree(address, port)) {
			throw new IllegalStateException(MANAGEMENT_PORT + "=" + port + " is already in use on " + address
					+ ". Set a different port, or -1 to switch the management endpoints off.");
		}
	}

	static boolean isFree(String address, int port) {
		// a default server socket has the SO_REUSEADDR setting the server uses, so a
		// port left in TIME_WAIT by a restart is reported as free
		try (ServerSocket socket = new ServerSocket()) {
			socket.bind(new InetSocketAddress(address, port));
			return true;
		} catch (IOException e) {
			return false;
		}
	}

}
