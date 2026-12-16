package com.nihongoquest.server.network;

import com.nihongoquest.common.protocol.Message;
import com.nihongoquest.common.protocol.MessageType;
import com.nihongoquest.common.protocol.Payloads;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.net.Socket;

import static org.junit.jupiter.api.Assertions.*;

class ClientHandlerTrafficTest {
    @Test void redactsPasswordFromTrafficWire() throws Exception {
        ClientHandler handler = new ClientHandler(new Socket());
        Method method = ClientHandler.class.getDeclaredMethod("safeWire", Message.class);
        method.setAccessible(true);
        String secret = "very-secret-password";
        Message message = new Message(MessageType.LOGIN,
                Payloads.credentials("sakura", secret));
        String wire = (String) method.invoke(handler, message);
        assertFalse(wire.contains(secret));
        assertTrue(wire.contains("***"));
    }
}
