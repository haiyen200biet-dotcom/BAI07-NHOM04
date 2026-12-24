package server;

import common.Constants;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * @author TranXuanVinh - 2380602572 - 23DTHE4
 * Server echo song song TCP 6040 va UDP 6041 de do RTT (nhom 04 - G041)
 */
public class MeasureServer {

    public static void main(String[] args) {
        System.out.println("[MEASURE SERVER G041] Bat dau echo tai TCP "
                + Constants.TCP_PORT + " va UDP " + Constants.UDP_PORT + "...");

        Thread udpThread = new Thread(MeasureServer::runUdpEcho, "UDP-Echo");
        udpThread.start();

        try (ServerSocket serverSocket = new ServerSocket(Constants.TCP_PORT)) {
            while (true) {
                Socket client = serverSocket.accept();
                client.setTcpNoDelay(true); // Gui ngay, khong gom goi (tat Nagle)
                new Thread(() -> handleTcpEcho(client), "TCP-Echo").start();
            }
        } catch (IOException e) {
            System.err.println("[TCP ECHO ERROR] " + e.getMessage());
        }
    }

    private static void runUdpEcho() {
        try (DatagramSocket socket = new DatagramSocket(Constants.UDP_PORT)) {
            byte[] buf = new byte[Constants.UDP_BUFFER_SIZE];
            while (true) {
                DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                socket.receive(pkt);

                if (pkt.getLength() < 4) continue;
                String magic = new String(pkt.getData(), pkt.getOffset(), 4, StandardCharsets.US_ASCII);
                if (!Constants.MAGIC_STR.equals(magic)) {
                    System.out.println("[UDP DROP] Sai dinh danh: " + magic);
                    continue;
                }

                // Echo nguyen goi tin ve dung endpoint gui (giu nguyen seq & sentTimeNanos)
                DatagramPacket reply = new DatagramPacket(
                        pkt.getData(), pkt.getOffset(), pkt.getLength(), pkt.getSocketAddress());
                socket.send(reply);
            }
        } catch (IOException e) {
            System.err.println("[UDP ECHO ERROR] " + e.getMessage());
        }
    }

    private static void handleTcpEcho(Socket socket) {
        System.out.println("[TCP ECHO] Ket noi tu " + socket.getRemoteSocketAddress());
        try (DataInputStream dis = new DataInputStream(socket.getInputStream());
             DataOutputStream dos = new DataOutputStream(socket.getOutputStream())) {

            byte[] packet = new byte[Constants.UDP_POS_PACKET_SIZE]; // 25 byte (cung kich thuoc UDP)
            while (true) {
                dis.readFully(packet);
                String magic = new String(packet, 0, 4, StandardCharsets.US_ASCII);
                if (!Constants.MAGIC_STR.equals(magic)) {
                    System.out.println("[TCP DROP] Sai dinh danh: " + magic);
                    break;
                }
                dos.write(packet);
                dos.flush();
            }
        } catch (EOFException e) {
            System.out.println("[TCP ECHO] Client da ngat ket noi.");
        } catch (IOException e) {
            System.out.println("[TCP ECHO] Dong ket noi: " + e.getMessage());
        }
    }
}