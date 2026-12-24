package client;

import common.Constants;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Scanner;

/**
 * @author TranXuanVinh - 2380602572 - 23DTHE4
 */
public class GameClient {

    public static void main(String[] args) {
        String host = Constants.DEFAULT_SERVER_HOST;
        Scanner sc = new Scanner(System.in, StandardCharsets.UTF_8);

        System.out.print("Nhap IP Server (Enter de dung " + host + "): ");
        String inputHost = sc.nextLine().trim();
        if (!inputHost.isEmpty()) {
            host = inputHost;
        }

        System.out.print("Nhap ten nguoi choi: ");
        String playerName = sc.nextLine().trim();
        if (playerName.isEmpty()) playerName = "Player";

        try (Socket tcpSocket = new Socket(host, Constants.TCP_PORT);
             DataInputStream dis = new DataInputStream(tcpSocket.getInputStream());
             DataOutputStream dos = new DataOutputStream(tcpSocket.getOutputStream());
             DatagramSocket udpSocket = new DatagramSocket()) {

            // 1. Dang nhap qua TCP 6040
            dos.write(Constants.MAGIC_BYTES);
            dos.writeByte(Constants.TCP_LOGIN);
            dos.writeUTF(playerName);
            dos.flush();

            byte[] magic = new byte[4];
            dis.readFully(magic);
            byte type = dis.readByte();
            if (!Constants.MAGIC_STR.equals(new String(magic, StandardCharsets.US_ASCII))
                    || type != Constants.TCP_LOGIN_OK) {
                System.out.println("Dang nhap that bai!");
                return;
            }

            int playerId = dis.readInt();
            int mapW = dis.readInt();
            int mapH = dis.readInt();
            System.out.println("[TCP OK] Dang nhap thanh cong! playerId=" + playerId
                    + " | Ban do: " + mapW + "x" + mapH);

            InetAddress serverAddr = InetAddress.getByName(host);

            // 2. Thread nhan goi STATE tu UDP 6041
            Thread recvThread = new Thread(() -> {
                byte[] buf = new byte[Constants.UDP_BUFFER_SIZE];
                while (!udpSocket.isClosed()) {
                    try {
                        DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                        udpSocket.receive(pkt);
                        ByteBuffer bb = ByteBuffer.wrap(pkt.getData(), pkt.getOffset(), pkt.getLength());
                        byte[] m = new byte[4];
                        bb.get(m);
                        byte t = bb.get();
                        if (t == Constants.UDP_STATE) {
                            int sSeq = bb.getInt();
                            long echoTime = bb.getLong();
                            int count = bb.get() & 0xFF;
                            double rttMs = (System.nanoTime() - echoTime) / 1_000_000.0;
                            System.out.printf("[UDP STATE #%d] RTT=%.2f ms | So nguoi=%d%n",
                                    sSeq, rttMs, count);
                        }
                    } catch (IOException e) {
                        if (!udpSocket.isClosed()) {
                            System.err.println("[UDP RECV ERROR] " + e.getMessage());
                        }
                    }
                }
            }, "UDP-Recv");
            recvThread.setDaemon(true);
            recvThread.start();

            // 3. Gui thu 100 goi vi tri (20 lan/giay = 50ms/goi)
            int x = mapW / 2, y = mapH / 2;
            for (int seq = 1; seq <= 100; seq++) {
                x = (x + 1) % mapW;
                ByteBuffer bb = ByteBuffer.allocate(Constants.UDP_POS_PACKET_SIZE);
                bb.put(Constants.MAGIC_BYTES);
                bb.put(Constants.UDP_POS);
                bb.putInt(playerId);
                bb.putInt(seq);
                bb.putLong(System.nanoTime());
                bb.putShort((short) x);
                bb.putShort((short) y);

                byte[] data = bb.array();
                udpSocket.send(new DatagramPacket(data, data.length, serverAddr, Constants.UDP_PORT));
                Thread.sleep(Constants.TICK_MS);
            }
            System.out.println("Da gui xong 100 goi vi tri mau!");

        } catch (Exception e) {
            System.err.println("[CLIENT ERROR] " + e.getMessage());
        }
    }
}
