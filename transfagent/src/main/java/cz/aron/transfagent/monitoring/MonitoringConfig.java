package cz.aron.transfagent.monitoring;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.PropertySource;

import io.micrometer.core.instrument.binder.jvm.JvmHeapPressureMetrics;

/**
 * The Actuator defaults of the agent ({@code monitoring-defaults.properties}): the
 * exposed endpoints and the readiness group the deployment scripts read. They are
 * the lowest-precedence source, so a deployment's configuration overrides any of
 * them, and the test suite runs on them too.
 */
@Configuration
@PropertySource("classpath:monitoring-defaults.properties")
public class MonitoringConfig {

	/**
	 * Heap still in use after a garbage collection
	 * ({@code jvm_memory_usage_after_gc_percent}); Spring Boot 2.3 does not register
	 * it on its own.
	 */
	@Bean
	@ConditionalOnMissingBean
	public JvmHeapPressureMetrics jvmHeapPressureMetrics() {
		return new JvmHeapPressureMetrics();
	}

}
