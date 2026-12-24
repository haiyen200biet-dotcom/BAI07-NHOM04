package server;

import common.Constants;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * @author TranXuanVinh - 2380602572 - 23DTHE4
 */
public class GameServer {

    private static final AtomicInteger NEXT_PLAYER_ID = new AtomicInteger(1);
    private static final AtomicInteger SERVER_SEQ = new AtomicInteger(1);
    private static final Map<Integer, PlayerInfo> PLAYERS = new ConcurrentHashMap<>();

    static class PlayerInfo {
        final int id;
        final String name;
        volatile int x = Constants.MAP_WIDTH / 2;
        volatile int y = Constants.MAP_HEIGHT / 2;
        volatile int score = 0;
        volatile int lastSeq = -1;
        volatile SocketAddress udpEndpoint = null;

        PlayerInfo(int id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    public static void main(String[] args) {
        System.out.println("[SERVER G041] Khoi dong BT05 (TCP " + Constants.TCP_PORT
                + ", UDP " + Constants.UDP_PORT + ")...");

        // Luong UDP chay song song voi TCP
        Thread udpThread = new Thread(GameServer::runUdpServer, "UDP-Server");
        udpThread.start();

        // Luong chinh xu ly TCP (dang nhap, chat, diem)
        try (ServerSocket serverSocket = new ServerSocket(Constants.TCP_PORT)) {
            while (true) {
                Socket clientSocket = serverSocket.accept();
                new Thread(() -> handleTcpClient(clientSocket), "TCP-Client").start();
            }
        } catch (IOException e) {
            System.err.println("[TCP ERROR] " + e.getMessage());
        }
    }

    private static void handleTcpClient(Socket socket) {
        int playerId = -1;
        try (DataInputStream dis = new DataInputStream(socket.getInputStream());
             DataOutputStream dos = new DataOutputStream(socket.getOutputStream())) {

            while (true) {
                byte[] magic = new byte[4];
                dis.readFully(magic);
                String magicStr = new String(magic, StandardCharsets.US_ASCII);
                if (!Constants.MAGIC_STR.equals(magicStr)) {
                    System.out.println("[TCP DROP] Sai dinh danh: " + magicStr);
                    break;
                }

                byte type = dis.readByte();
                if (type == Constants.TCP_LOGIN) {
                    String name = dis.readUTF();
                    playerId = NEXT_PLAYER_ID.getAndIncrement();
                    PlayerInfo p = new PlayerInfo(playerId, name);
                    PLAYERS.put(playerId, p);

                    dos.write(Constants.MAGIC_BYTES);
                    dos.writeByte(Constants.TCP_LOGIN_OK);
                    dos.writeInt(playerId);
                    dos.writeInt(Constants.MAP_WIDTH);
                    dos.writeInt(Constants.MAP_HEIGHT);
                    dos.flush();

                    System.out.println("[TCP LOGIN] Player #" + playerId + " (" + name
                            + ") tu " + socket.getRemoteSocketAddress());
                } else if (type == Constants.TCP_CHAT) {
                    String msg = dis.readUTF();
                    System.out.println("[TCP CHAT] #" + playerId + ": " + msg);
                }
            }
        } catch (EOFException e) {
            System.out.println("[TCP DISCONNECT] Player #" + playerId + " da thoat.");
        } catch (IOException e) {
            System.out.println("[TCP CLOSED] Player #" + playerId + ": " + e.getMessage());
        } finally {
            if (playerId != -1) {
                PLAYERS.remove(playerId);
            }
            try {
                socket.close();
            } catch (IOException ignored) {}
        }
    }

    private static void runUdpServer() {
        try (DatagramSocket udpSocket = new DatagramSocket(Constants.UDP_PORT)) {
            byte[] buf = new byte[Constants.UDP_BUFFER_SIZE];

            while (true) {
                DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                udpSocket.receive(pkt);

                if (pkt.getLength() < 5) {
                    System.out.println("[UDP DROP] Goi qua ngan tu " + pkt.getSocketAddress());
                    continue;
                }

                ByteBuffer bb = ByteBuffer.wrap(pkt.getData(), pkt.getOffset(), pkt.getLength());
                byte[] magic = new byte[4];
                bb.get(magic);
                String magicStr = new String(magic, StandardCharsets.US_ASCII);

                if (!Constants.MAGIC_STR.equals(magicStr)) {
                    System.out.println("[UDP DROP] Sai dinh danh '" + magicStr
                            + "' tu " + pkt.getSocketAddress());
                    continue;
                }

                byte type = bb.get();
                if (type == Constants.UDP_POS && pkt.getLength() >= Constants.UDP_POS_PACKET_SIZE) {
                    int playerId = bb.getInt();
                    int seq = bb.getInt();
                    long sentTimeNanos = bb.getLong();
                    short x = bb.getShort();
                    short y = bb.getShort();

                    PlayerInfo p = PLAYERS.get(playerId);
                    if (p == null) {
                        System.out.println("[UDP DROP] Player #" + playerId + " chua dang nhap TCP!");
                        continue;
                    }
                    if (seq <= p.lastSeq) {
                        continue; // Bo goi den muon / trung
                    }

                    p.lastSeq = seq;
                    p.x = x;
                    p.y = y;
                    p.udpEndpoint = pkt.getSocketAddress(); // Luu endpoint thuc te de xuyen NAT

                    // Phan hoi trang thai (kem echo sentTimeNanos de client do RTT)
                    broadcastState(udpSocket, sentTimeNanos);
                }
            }
        } catch (IOException e) {
            System.err.println("[UDP ERROR] " + e.getMessage());
        }
    }

    private static void broadcastState(DatagramSocket udpSocket, long echoTimeNanos) throws IOException {
        int count = PLAYERS.size();
        // [4B MAGIC][1B TYPE][4B serverSeq][8B echoTime][1B count] + count * (4+2+2+4)
        ByteBuffer out = ByteBuffer.allocate(18 + count * 12);
        out.put(Constants.MAGIC_BYTES);
        out.put(Constants.UDP_STATE);
        out.putInt(SERVER_SEQ.getAndIncrement());
        out.putLong(echoTimeNanos);
        out.put((byte) count);

        for (PlayerInfo p : PLAYERS.values()) {
            out.putInt(p.id);
            out.putShort((short) p.x);
            out.putShort((short) p.y);
            out.putInt(p.score);
        }

        byte[] data = out.array();
        for (PlayerInfo p : PLAYERS.values()) {
            if (p.udpEndpoint != null) {
                DatagramPacket reply = new DatagramPacket(data, data.length, p.udpEndpoint);
                udpSocket.send(reply);
            }
        }
    }
}