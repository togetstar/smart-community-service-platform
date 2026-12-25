package testsupport;

import java.nio.charset.StandardCharsets;
import javax.sql.DataSource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

public final class PetFixture {
    private PetFixture() {}
    public static void install(DataSource source) throws Exception {
        try (var connection = source.getConnection()) {
            if (!connection.getMetaData().getURL().startsWith("jdbc:h2:mem:forum"))
                throw new IllegalStateException("Pet fixture requires an in-memory forum test database");
        }
        String sql = new ClassPathResource("db/migration/V20261225150000__m8_pet.sql")
                .getContentAsString(StandardCharsets.UTF_8)
                .replace(" ENGINE=InnoDB DEFAULT CHARSET=utf8mb4", "");
        var populator = new ResourceDatabasePopulator(new ByteArrayResource(sql.getBytes(StandardCharsets.UTF_8)));
        populator.setSqlScriptEncoding("UTF-8");
        populator.execute(source);
    }
}
