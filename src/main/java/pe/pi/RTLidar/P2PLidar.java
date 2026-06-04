/*
    A WHIP client for raspberry pi
    Copyright (C) 2021  Tim Panton

    This program is free software; you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation; either version 2 of the License, or
    (at your option) any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License along
    with this program; if not, write to the Free Software Foundation, Inc.,
    51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.
 */
package pe.pi.RTLidar;

import pe.pi.RTLidar.util.OAWsListener;
import com.phono.srtplight.Log;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.security.InvalidKeyException;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.NoSuchProviderException;
import java.security.SecureRandom;
import java.security.SignatureException;
import java.security.cert.CertificateException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import static pe.pi.RTLidar.RTLidar.port;
import pe.pi.RTLidar.richbeam.UDPListener;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.SimpleFileServer;
import com.sun.net.httpserver.SimpleFileServer.OutputLevel;
import java.net.InetSocketAddress;
import java.nio.file.Path;

/**
 *
 * @author thp
 */
public class P2PLidar {
    static final Path CWD = Path.of("./static").toAbsolutePath();

    static final SecureRandom random = new SecureRandom();
    static Map<String, RTLidar> clients = Collections.synchronizedMap(new HashMap());

    public static void main(String args[]) throws IOException, URISyntaxException {
        Log.setLevel(Log.INFO);
        java.security.Security.insertProviderAt(new BouncyCastleProvider(), 0);


        try {
            DTLS.mkCertNKey();
        } catch (IOException | InvalidKeyException | KeyStoreException | NoSuchAlgorithmException | NoSuchProviderException | SignatureException | CertificateException x) {
            Log.error("Can't make cert" + x.getMessage());
            System.exit(-1);
        }

        var fileHandler = SimpleFileServer.createFileHandler(CWD);

        var LOOPBACK_ADDR = new InetSocketAddress("localhost", 8001);
        var outputFilter = SimpleFileServer.createOutputFilter(System.out, OutputLevel.VERBOSE);
        var server = HttpServer.create(LOOPBACK_ADDR, 10, "/", fileHandler, outputFilter);
        server.start();


        Log.info(" Server started on port 8001");
         

        String finger = UUID.randomUUID().toString();
        String base = "wss://pi.pe/websocket/?finger=";
        String wss = base + "RTL" + finger;
        P2PLidar lid = new P2PLidar(wss);

        try {
            UDPListener l = new UDPListener(port) {
                @Override
                public void hark(DatagramPacket p) {
                    byte[] mess = p.getData();
                    var viewers = clients.values();
                    for (var v : viewers) {
                        try {
                            v.sendTo(mess, 0, mess.length);
                        } catch (IOException ex) {
                            Log.warn("cant send to DTLS" + ex);
                        }
                    }

                }
            };
            l.start();

        } catch (Exception ex) {
            Log.error("cant connect to Lidar " + ex);
        }
        Log.info("lidar.html?id=RTL"+finger);
    }

    private final String wss;
    private boolean failed = false;
    private static String prefix = "ZZ"; // avoids clashes with Hex based actual client ids
    private static ScheduledExecutorService ex;
    private static ExecutorService mex;

    WebSocket.Builder wsbuilder;

    private P2PLidar(String wss) throws IOException, URISyntaxException {
        this.wss = wss;

        if (mex == null) {
            mex = Executors.newFixedThreadPool(1);
        }
        wsbuilder = HttpClient.newBuilder().executor(mex).build().newHttpClient()
                .newWebSocketBuilder();
        OAWsListener wsl = new OAWsListener(wsbuilder, wss) {
            @Override
            public String makeAnswer(String offer) {
                String ret = null;
                try {
                    RTLidar li = new RTLidar(offer) {
                        @Override
                        void stopped() {
                            Log.info("delete client session " + session);
                            clients.remove(session);
                        }
                    };
                    String session = li.getSessionId();
                    Log.info("added new client session " + session);
                    ret = li.makeAnswer();

                    clients.put(session, li);

                } catch (Exception ex) {
                    Log.error("Can't make answer" + ex.getMessage());
                }
                return ret;
            }
        };
    }
}
