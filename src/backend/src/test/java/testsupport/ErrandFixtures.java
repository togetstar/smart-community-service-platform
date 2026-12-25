package testsupport;

import java.nio.charset.StandardCharsets;
import javax.sql.DataSource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

public final class ErrandFixtures {
    private ErrandFixtures() {}

    public static void install(DataSource source, boolean mysql) throws Exception {
        var migration=new ClassPathResource("db/migration/V20261225160000__m7_errand.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        if (!mysql) migration=migration.replace(" CHARACTER SET ascii COLLATE ascii_bin","")
                .replace(" ENGINE=InnoDB DEFAULT CHARSET=utf8mb4","");
        new ResourceDatabasePopulator(new ByteArrayResource(migration.getBytes(StandardCharsets.UTF_8))).execute(source);
    }
}
