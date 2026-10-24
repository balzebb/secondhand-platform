package cn.campus.secondhand;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(exclude=org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration.class)
@EnableScheduling
public class SecondhandApplication {
    public static void main(String[] args) throws Exception {
        if(args.length>0&&"--verify-schema".equals(args[0])){SchemaVerificationCommand.run(args);return;}
        if(args.length>0&&("--adopt-schema".equals(args[0])||"--adopt-isolated-schema".equals(args[0]))){SchemaAdoptionCommand.run(args);return;}
        if(args.length>0&&("--initialize-schema".equals(args[0])||"--initialize-schema-v4".equals(args[0])||"--initialize-schema-v5".equals(args[0])||"--upgrade-isolated-schema-v5".equals(args[0]))){SchemaInitializationCommand.run(args);return;}
        if(args.length>0&&("--upgrade-isolated-schema".equals(args[0])||"--upgrade-schema".equals(args[0])||"--check-normal-upgrade".equals(args[0])||"--upgrade-schema-v5".equals(args[0])||"--check-normal-upgrade-v5".equals(args[0]))){SchemaUpgradeCommand.run(args);return;}
        SpringApplication.run(SecondhandApplication.class, args);
    }
}
