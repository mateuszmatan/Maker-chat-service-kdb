package com.bbh.itss.makerchat.servicekdb.support

import com.kx.c

import java.util.concurrent.CopyOnWriteArrayList

/**
 * In-process KDB stand-in that speaks the real IPC protocol (through the server side of the kx driver),
 * so tests exercise the real connection pool, handshake and (de)serialisation without a KDB instance.
 * The handler gets the q text of every sync call and returns the answer; an IllegalArgumentException
 * is sent back as a q error ('message). The optional second closure decides whether a login is accepted.
 */
class FakeKdbServer implements Closeable {

    final List<String> credentials = new CopyOnWriteArrayList<>()
    final List<String> queries = new CopyOnWriteArrayList<>()
    private final List<c> connections = new CopyOnWriteArrayList<>()
    private final ServerSocket socket = new ServerSocket(0, 50, InetAddress.loopbackAddress)
    private final Closure handler
    private final Closure<Boolean> acceptLogin

    FakeKdbServer(Closure handler, Closure<Boolean> acceptLogin = { true }) {
        this.handler = handler
        this.acceptLogin = acceptLogin
        Thread.startDaemon('fake-kdb-accept') { acceptLoop() }
    }

    int getPort() { socket.localPort }

    int getConnectionCount() { connections.size() }

    private void acceptLoop() {
        while (!socket.closed) {
            try {
                c conn = new c(socket, { String login -> credentials << login; acceptLogin(login) } as c.IAuthenticate)
                connections << conn
                Thread.startDaemon('fake-kdb-conn') { serve(conn) }
            } catch (IOException ignored) {
                // server closed, login rejected or a client dropped during the handshake
            }
        }
    }

    private void serve(c conn) {
        try {
            while (true) {
                String query = new String((char[]) conn.k())
                queries << query
                try {
                    conn.kr(query == '1+1' ? 2L : handler(query))
                } catch (IllegalArgumentException e) {
                    conn.ke(e.message)
                }
            }
        } catch (Exception ignored) {
            // client closed the connection
        }
    }

    @Override
    void close() {
        socket.close()
        connections.each { try { it.close() } catch (IOException ignored) { } }
    }
}
