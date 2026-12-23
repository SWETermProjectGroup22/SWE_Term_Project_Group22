package nfr2;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;

/**
 * Measurement only, never part of the application. Since EVR-36 the student comes from the login, and the
 * application has three demo students (ADR-003); the NFR-2 workload needs a different student per request.
 * This adds synthetic students with the password hash of S-0001, so a login costs the same as before.
 */
@AutoConfiguration
public class ExtraStudents {

    @Bean
    static BeanPostProcessor addExtraStudents() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String name) {
                if (bean instanceof InMemoryUserDetailsManager users) {
                    String hash = users.loadUserByUsername("S-0001").getPassword();
                    for (int i = 10000; i < 12000; i++) {
                        users.createUser(User.withUsername("S-" + i).password(hash).roles("STUDENT").build());
                    }
                }
                return bean;
            }
        };
    }
}
