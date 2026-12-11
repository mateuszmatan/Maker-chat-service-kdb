package com.bbh.itss.makerchat.servicekdb.support

import com.kx.c

import java.util.concurrent.CopyOnWriteArrayList

class FakeKdbServer implements Closeable {

    final List<String> credentials = new CopyOnWriteArrayList<>()
    final List<String> queries = new CopyOnWriteArrayList<>()
    private final List<c> connections = new CopyOnWriteArrayList<>()
    private final ServerSocket socket = new ServerSocket(0, 50, InetAddress.loopbackAddress)
    private static final String POOL_VALIDATION_QUERY = '1+1'

    private final Closure answerQuery
    private final Closure<Boolean> acceptLogin

    FakeKdbServer(Closure answerQuery, Closure<Boolean> acceptLogin = { true }) {
        this.answerQuery = answerQuery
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
            } catch (IOException serverClosedOrHandshakeFailed) {
            }
        }
    }

    private void serve(c conn) {
        try {
            while (true) {
                String query = new String((char[]) conn.k())
                queries << query
                try {
                    conn.kr(query == POOL_VALIDATION_QUERY ? 2L : answerQuery(query))
                } catch (IllegalArgumentException kdbError) {
                    conn.ke(kdbError.message)
                }
            }
        } catch (Exception clientDisconnected) {
        }
    }

    @Override
    void close() {
        socket.close()
        connections.each { try { it.close() } catch (IOException alreadyClosed) { } }
    }
}
