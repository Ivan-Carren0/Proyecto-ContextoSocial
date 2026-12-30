package cl.entrenos.account.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

@Component
public class AdminBootstrapRunner implements ApplicationRunner, EnvironmentAware {

    private final AdminBootstrapService bootstrapService;
    private final String email;
    private final String password;
    private Environment environment;

    public AdminBootstrapRunner(AdminBootstrapService bootstrapService,
                                @Value("${entrenos.admin.bootstrap.email:}") String email,
                                @Value("${entrenos.admin.bootstrap.password:}") String password) {
        this.bootstrapService = bootstrapService;
        this.email = email;
        this.password = password;
    }

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        boolean production = environment != null
                && (environment.acceptsProfiles(Profiles.of("prod"))
                || "production".equalsIgnoreCase(environment.getProperty("VERCEL_ENV")));
        bootstrapService.bootstrap(email, password, production);
    }
}
