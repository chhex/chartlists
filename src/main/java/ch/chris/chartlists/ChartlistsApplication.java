package ch.chris.chartlists;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class ChartlistsApplication {

    public static void main(String[] args) {
        SpringApplication.run(ChartlistsApplication.class, args);
    }

}
