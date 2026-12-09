package at.steinitz.uci;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * UCI über TCP. Standardmäßig nur an die Loopback-Schnittstelle gebunden (127.0.0.1).
 * Bindung an eine LAN-Adresse ist nur mit gesetztem Passwort erlaubt; der Client muss dann
 * als erste Zeile {@code auth <passwort>} senden. Eine Verbindung zur selben Zeit, keine Telemetrie.
 */
public final class UciTcpServer {
    private final int port;
    private final String bindAddress;
    private final String password;
    private volatile boolean running = true;
    private ServerSocket server;

    public UciTcpServer(int port, String bindAddress, String password) {
        this.port = port;
        this.bindAddress = bindAddress == null ? "127.0.0.1" : bindAddress;
        this.password = password;
    }

    public void serve() throws IOException {
        InetAddress addr = InetAddress.getByName(bindAddress);
        if (!addr.isLoopbackAddress()) {
            if (password == null || password.isEmpty())
                throw new IOException("Netzwerkbetrieb außerhalb von Loopback erfordert ein Passwort (--password).");
            if (!addr.isSiteLocalAddress() && !addr.isLinkLocalAddress() && !addr.isAnyLocalAddress())
                throw new IOException("Nur lokale Netzwerkadressen sind erlaubt (kein öffentlicher Dienst): " + addr);
        }
        server = new ServerSocket();
        server.setReuseAddress(true);
        server.bind(new InetSocketAddress(addr, port), 1);
        System.err.println("Steinitz UCI-TCP lauscht auf " + addr.getHostAddress() + ":" + server.getLocalPort());
        while (running) {
            try (Socket s = server.accept()) {
                if (!addr.isLoopbackAddress() && !isLocalPeer(s.getInetAddress())) {
                    continue; // fremde Netze ablehnen
                }
                handle(s);
            } catch (IOException e) {
                if (running) System.err.println("Verbindungsfehler: " + e.getMessage());
            }
        }
    }

    public int localPort() { return server == null ? -1 : server.getLocalPort(); }

    public void close() throws IOException {
        running = false;
        if (server != null) server.close();
    }

    private static boolean isLocalPeer(InetAddress a) {
        return a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress();
    }

    private void handle(Socket s) throws IOException {
        s.setTcpNoDelay(true);
        BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
        PrintStream out = new PrintStream(s.getOutputStream(), true, StandardCharsets.UTF_8);
        if (password != null && !password.isEmpty()) {
            String first = in.readLine();
            String expected = "auth " + password;
            if (first == null || !MessageDigest.isEqual(first.trim().getBytes(StandardCharsets.UTF_8),
                    expected.getBytes(StandardCharsets.UTF_8))) {
                out.println("info string Authentifizierung fehlgeschlagen");
                return;
            }
            out.println("info string authentifiziert");
        }
        new UciSession(in, out).run();
    }
}
