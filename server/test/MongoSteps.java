import com.mongodb.client.MongoClients;
import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.bson.Document;
import org.junit.jupiter.api.Assumptions;

import java.time.Instant;
import java.util.TimeZone;
import java.util.UUID;

import static com.mongodb.client.model.Filters.eq;
import static org.junit.jupiter.api.Assertions.*;

public class MongoSteps {

    private final MyWorld world;
    // fuseau de la JVM avant un scénario qui le change
    private TimeZone previousZone;

    public MongoSteps(MyWorld world) {
        this.world = world;
    }

    @Given("une pile TCP branchée sur un vrai MongoDB")
    public void startStack() throws Exception {
        String mongoUrl = System.getenv("MONGO_URL");
        Assumptions.assumeTrue(mongoUrl != null && !mongoUrl.isBlank(), "MONGO_URL non défini : scénario ignoré");

        world.mongoClient = MongoClients.create(mongoUrl);
        world.db = world.mongoClient.getDatabase("weatherapi");

        MongoDataDriver mongoDriver = new MongoDataDriver(mongoUrl);
        assertTrue(mongoDriver.init());
        world.startServer(world.http, mongoDriver);
    }

    @When("le client stocke une analyse unique de valeur {string}")
    public void storeAnalysis(String value) throws Exception {
        world.analysisType = "it-analysis-" + UUID.randomUUID();
        world.lastAnswer = world.send("STOREANALYSIS " + world.analysisType + " 2026-11-04T19:51:27 " + value);
    }

    @Then("la mesure est enregistrée en base avec la valeur {string}")
    public void measureStored(String value) {
        Document stored = world.db.getCollection("measures").find(eq("type", world.analysisType)).first();
        assertNotNull(stored, "la mesure doit être en base");
        assertEquals(value, stored.getString("value"));
    }

    @Given("le serveur est à l'heure de {string}")
    public void serverZone(String zone) {
        previousZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone(zone));
    }

    @After
    public void restoreZone() {
        if (previousZone != null) {
            TimeZone.setDefault(previousZone);
        }
    }

    @When("le client stocke une analyse datée du {string}")
    public void storeAnalysisAt(String date) throws Exception {
        world.analysisType = "it-analysis-" + UUID.randomUUID();
        world.lastAnswer = world.send("STOREANALYSIS " + world.analysisType + " " + date + " 1");
    }

    @Then("la mesure est enregistrée en base à l'instant {string}")
    public void measureStoredAt(String instant) {
        Document stored = world.db.getCollection("measures").find(eq("type", world.analysisType)).first();
        assertNotNull(stored, "la mesure doit être en base");
        assertEquals(Instant.parse(instant), stored.getDate("date").toInstant());
    }
}
