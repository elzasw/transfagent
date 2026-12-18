package cz.aron.transfagent;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.security.SecurityProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.configuration.WebSecurityConfigurerAdapter;

/**
 * Spring Boot's default security for an agent without the UI ({@code ui.enabled}
 * not {@code true}): every request needs a login, as before the agent had
 * {@link ActuatorSecurityConfig}, whose declaration switches Boot's own default
 * off. The adapter's defaults are exactly Boot's ({@code SpringBootWebSecurityConfiguration}).
 * <p>
 * With the UI on, {@link SecurityConfig} applies instead.
 */
@Configuration
@ConditionalOnExpression("!'${ui.enabled:false}'.equalsIgnoreCase('true')")
@Order(SecurityProperties.BASIC_AUTH_ORDER)
public class DefaultSecurityConfig extends WebSecurityConfigurerAdapter {

}
