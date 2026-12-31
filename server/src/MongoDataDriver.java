import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Updates;
import org.bson.Document;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;

import org.bson.codecs.configuration.CodecProvider;
import org.bson.codecs.configuration.CodecRegistry;
import org.bson.codecs.pojo.PojoCodecProvider;
import org.bson.codecs.pojo.annotations.BsonProperty;
import org.bson.types.ObjectId;

import static com.mongodb.MongoClientSettings.getDefaultCodecRegistry;
import static org.bson.codecs.configuration.CodecRegistries.fromProviders;
import static org.bson.codecs.configuration.CodecRegistries.fromRegistries;

import static com.mongodb.client.model.Filters.eq;

public class MongoDataDriver implements DataDriver {

    private String mongoURL;
    private CodecProvider pojoCodecProvider;
    private CodecRegistry pojoCodecRegistry;
    private MongoClient mongoClient;
    private MongoDatabase database;
    MongoCollection<Measure> measures;
    MongoCollection<Module> modules;
    MongoCollection<Chipset> chipsets;

    public MongoDataDriver(String mongoURL) {
        this.mongoURL = mongoURL;
        pojoCodecProvider = PojoCodecProvider.builder().automatic(true).build();
        pojoCodecRegistry = fromRegistries(getDefaultCodecRegistry(), fromProviders(pojoCodecProvider));
    }

    public boolean init()  {
        mongoClient = MongoClients.create(mongoURL);
        try {
            database = mongoClient.getDatabase("weatherapi").withCodecRegistry(pojoCodecRegistry);
            measures = database.getCollection("measures", Measure.class);
            modules = database.getCollection("modules", Module.class);
            chipsets = database.getCollection("chipsets", Chipset.class);
        }
        catch(IllegalArgumentException e) {
            return false;
        }
        return true;
    }

    private ObjectId getModuleId(String moduleKey) {
        Module module = modules.find(eq("key",moduleKey)).first();
        if (module != null) {
            System.out.println(module.getKey()+ " -> "+module.getId());

            return module.getId();
        }
        return null;
    }

    private ObjectId getChipsetId(String chipsetName) {
        Chipset chipset = chipsets.find(eq("name",chipsetName)).first();
        if (chipset != null) {
            System.out.println(chipset.getName()+ " -> "+chipset.getId());

            return chipset.getId();
        }
        return null;
    }

    public synchronized String autoRegisterModule(String uc, List<String> chipsets, double longitude, double latitude) {
        List<ObjectId> lst = new ArrayList<>();
        for(String chipset : chipsets) {
            ObjectId id = getChipsetId(chipset);
            if (id != null) {
                lst.add(id);
            }
        }
        // must generate an unique key
        UUID key = UUID.randomUUID();
        boolean stop = false;
        while(!stop) {
            ObjectId id = getModuleId(key.toString());
            if (id == null) {
                stop = true;
            }
            else {
                key = UUID.randomUUID();
            }
        }
        long nb = modules.estimatedDocumentCount()+1;
        String name = "module "+nb;
        String shortName = "mod"+nb;
        Module m = new Module(name, shortName, key.toString(), uc, lst);
        modules.insertOne(m);
        return "OK "+m.getName()+","+m.getShortName()+","+m.getKey();
    }

    // the protocol sends local dates without zone: they are in the time zone of the server (TZ),
    // like the dates sent to the api. Storing them directly would shift them by the UTC offset
    private static Instant toInstant(String date) {
        return LocalDateTime.parse(date).atZone(ZoneId.systemDefault()).toInstant();
    }

    public synchronized String saveMeasure(String type, String date, String value, String moduleKey) {

        ObjectId idModule = getModuleId(moduleKey);
        if (idModule == null) {
            return "ERR invalid module key";
        }
        Measure m = new Measure(type, toInstant(date), value, idModule);
        measures.insertOne(m);
        return "OK";
    }

    public synchronized String saveAnalysis(String type, String date, String value) {
        Measure m = new Measure(type, toInstant(date), value, null);
        measures.insertOne(m);
        return "OK";
    }

    public synchronized String getConfig(String moduleKey) {
        Module module = modules.find(eq("key",moduleKey)).first();
        if (module == null) {
            return "ERR invalid module key";
        }
        return "OK interval: " + module.getSendInterval();
    }

    // set the status of a module and refresh its last seen date
    public synchronized void setModuleStatus(String moduleKey, String status) {
        try {
            modules.updateOne(
                    Filters.eq("key", moduleKey),
                    Updates.combine(
                            Updates.set("status", status),
                            Updates.set("lastSeen", new java.util.Date())
                    )
            );
        } catch (Exception e) {
            System.err.println("cannot update status of module: " + e.getMessage());
        }
    }

    public synchronized void createModuleOfflineAlert(String moduleKey) {
        System.out.println("Creating offline alert for module: " + moduleKey);
    }
}
