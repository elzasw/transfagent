package cz.aron.transfagent;

import org.springframework.boot.actuate.autoconfigure.security.servlet.EndpointRequest;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.WebSecurityConfigurerAdapter;
import org.springframework.security.config.http.SessionCreationPolicy;

/**
 * The Actuator endpoints (health, Prometheus) need no login: the deployment scripts
 * read them, and they are protected by being bound to 127.0.0.1 on a port of their
 * own ({@code monitoring.ManagementPortListener}), as in Aron2, CAM and ELZA.
 * <p>
 * Checked before every other rule. Declaring it switches Spring Boot's default
 * security off, which {@link DefaultSecurityConfig} restores for the rest of the
 * application when the UI is off.
 */
@Configuration
@Order(1)
public class ActuatorSecurityConfig extends WebSecurityConfigurerAdapter {

	@Override
	protected void configure(HttpSecurity http) throws Exception {
		http.requestMatcher(EndpointRequest.toAnyEndpoint())
				.authorizeRequests().anyRequest().permitAll()
				.and().csrf().disable()
				.sessionManagement().sessionCreationPolicy(SessionCreationPolicy.STATELESS);
	}

}
