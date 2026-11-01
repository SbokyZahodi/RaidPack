package dev.projecty.launcher;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import static org.junit.jupiter.api.Assertions.*;

class AuthTest {
    @Test void acceptsJavaPlayOrOwnershipAndRejectsMissingAccess() throws Exception {
        Auth.requireJavaEntitlement(JsonParser.parseString("{\"items\":[{\"name\":\"game_minecraft\"}]}").getAsJsonObject());
        Auth.requireJavaEntitlement(JsonParser.parseString("{\"items\":[{\"name\":\"product_minecraft\"}]}").getAsJsonObject());
        assertThrows(IOException.class, () -> Auth.requireJavaEntitlement(JsonParser.parseString("{\"items\":[]}").getAsJsonObject()));
        assertThrows(IOException.class, () -> Auth.requireJavaEntitlement(JsonParser.parseString("{\"items\":[{\"name\":\"unrelated_product\"}]}").getAsJsonObject()));
    }
    @Test void absentPublisherRegistrationStopsBeforeOpeningBrowser() {
        assertThrows(IOException.class, () -> new Auth("").login());
    }
}
