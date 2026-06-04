package pe.pi.RTLidar.util;

import com.phono.srtplight.Log;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.WebSocket;
import java.net.http.WebSocket.Builder;
import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

/**
 *
 * @author thp
 */
public abstract class OAWsListener implements WebSocket.Listener {

    final String myAddress;
    private long pingSeen;
    boolean offer = false;
    WebSocket ws;
    long sent;
    StringBuffer prev;
    private boolean failed;
    private final String wssUrl;

    public OAWsListener(Builder wsbuilder, String wss) throws URISyntaxException, IOException {
        wssUrl = myAddress = wss;
        makeWs(wsbuilder);

    }

    abstract public String makeAnswer(String offer);

    @Override
    public void onError(WebSocket webSocket, Throwable error) {
        Log.error("got error on " + myAddress + " ->" + error.getMessage());
        failed = true;
        WebSocket.Listener.super.onError(webSocket, error); //To change body of generated methods, choose Tools | Templates.
    }

    @Override
    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
        Log.debug("got disconnected on " + myAddress + " ->" + reason + " " + statusCode);
        failed = (statusCode != WebSocket.NORMAL_CLOSURE);
        return WebSocket.Listener.super.onClose(webSocket, statusCode, reason); //To change body of generated methods, choose Tools | Templates.
    }

    @Override
    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {

        if (last) {
            String msg = (prev != null)
                    ? prev.append(data).toString() : data.toString();
            prev = null;
            Log.debug("inbound websocket message: " + msg);
            String answer = makeAnswer(msg);
            sendString(answer);

        } else {
            Log.debug("partial websocket message!" + data);
            if (prev == null) {
                prev = new StringBuffer(data);
            } else {
                prev.append(data);
            }

        }
        return WebSocket.Listener.super.onText(webSocket, data, last); //To change body of generated methods, choose Tools | Templates.
    }

    void dropWs() {
        if (!ws.isInputClosed() && !ws.isOutputClosed()) {
            ws.sendClose(WebSocket.NORMAL_CLOSURE, "");
        }
    }

    @Override
    public void onOpen(WebSocket webSocket) {

        Log.debug("Got connected to: " + this.wssUrl);
        ws = webSocket;
        WebSocket.Listener.super.onOpen(webSocket); //To change body of generated methods, choose Tools | Templates.
    }

    void makeWs(WebSocket.Builder wsbuilder) throws URISyntaxException, IOException {
        final URI dcUri = new URI(wssUrl);
        Log.debug("ws URI is : " + dcUri.toASCIIString());
        Log.debug("Started Connect to : " + wssUrl);

        wsbuilder.connectTimeout(Duration.ofMillis(50000)).buildAsync(dcUri, this).whenCompleteAsync((result, ex) -> {
            if (ex != null) {
                Log.error("open failed on " + dcUri + " because " + ex.getMessage());
                failed = true;
            } else {
                Log.debug("connected on " + dcUri);
            }
        });

    }

    public void sendString(String jsonData) {
        Log.debug("sending : " + jsonData);
        try {
            ws.sendText(jsonData, true).get();
        } catch (Exception ex) {
            Log.error("send failed on " + jsonData + " because " + ex.getMessage());
        }
    }

    private boolean isOpen() {
        return (ws != null) && (!ws.isInputClosed()) && (!ws.isOutputClosed());
    }
}
