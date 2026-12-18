package cz.aron.transfagent;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;

import cz.aron.transfagent.monitoring.ManagementPortListener;

@ComponentScan(basePackages = {"cz.aron.transfagent", "cz.aron.customizations"})
@SpringBootApplication
public class Application {

    public static void main(String[] args) {
        System.setProperty("spring.config.name", "transfagent");
        SpringApplication application = new SpringApplication(Application.class);
        // Actuator on a loopback port of its own; registered here only, so the tests keep it on the server port
        application.addListeners(new ManagementPortListener());
        application.run(args);
    }

}