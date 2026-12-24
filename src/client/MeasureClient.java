package client;

import common.Constants;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * @author TranXuanVinh - 2380602572 - 23DTHE4
 * Cong cu do RTT, so lan giat (>200ms), ti le mat goi & xuat CSV cho BT05
 */
public class MeasureClient {

    private static final double STUTTER_MS = 200.0;

    static class Sample {
        final int seq;
        final double rttMs;
        Sample(int seq, double rttMs) {
            this.seq = seq;
            this.rttMs = rttMs;
        }
    }

    public static void main(String[] args) throws Exception {
        Scanner sc = new Scanner(System.in, StandardCharsets.UTF_8);

        System.out.print("IP Server (Enter = 127.0.0.1, may A = 10.191.146.27): ");
        String host = sc.nextLine().trim();
        if (host.isEmpty()) host = Constants.DEFAULT_SERVER_HOST;

        System.out.print("Chon giao thuc (udp / tcp): ");
        String proto = sc.nextLine().trim().toLowerCase();
        if (!proto.equals("udp") && !proto.equals("tcp")) {
            System.out.println("Chi nhap 'udp' hoac 'tcp'.");
            return;
        }

        System.out.print("Nhan muc mat goi dang do (0 hoac 10): ");
        String lossLabel = sc.nextLine().trim();
        if (lossLabel.isEmpty()) lossLabel = "0";

        System.out.print("Lan do thu may (1, 2, 3): ");
        String runLabel = sc.nextLine().trim();
        if (runLabel.isEmpty()) runLabel = "1";

        System.out.print("Thoi gian do (giay, Enter = 60, test nhanh = 5): ");
        String durStr = sc.nextLine().trim();
        int durationSec = durStr.isEmpty() ? 60 : Integer.parseInt(durStr);

        int totalPackets = durationSec * Constants.UPDATE_HZ; // 60s * 20 = 1200 goi
        new File("logs_csv").mkdirs();
        String csvName = "logs_csv/" + proto + "_" + lossLabel + "pct_lan" + runLabel + ".csv";

        System.out.println("\nBat dau do " + proto.toUpperCase() + " -> " + host
                + " | " + durationSec + "s (" + totalPackets + " goi @ 20Hz)...");

        List<Sample> samples = Collections.synchronizedList(new ArrayList<>());
        Set<Integer> receivedSeqs = ConcurrentHashMap.newKeySet();
        AtomicLong lastRecvNano = new AtomicLong(System.nanoTime());
        AtomicLong stutterCount = new AtomicLong(0);

        if (proto.equals("udp")) {
            measureUdp(host, totalPackets, samples, receivedSeqs, lastRecvNano, stutterCount);
        } else {
            measureTcp(host, totalPackets, samples, receivedSeqs, lastRecvNano, stutterCount);
        }

        // Sap xep theo seq de luu CSV dep
        samples.sort(Comparator.comparingInt(s -> s.seq));

        double sum = 0, max = 0, min = Double.MAX_VALUE;
        for (Sample s : samples) {
            sum += s.rttMs;
            if (s.rttMs > max) max = s.rttMs;
            if (s.rttMs < min) min = s.rttMs;
        }
        double avg = samples.isEmpty() ? 0 : sum / samples.size();
        if (samples.isEmpty()) min = 0;
        double lossPct = 100.0 * (totalPackets - receivedSeqs.size()) / totalPackets;

        try (PrintWriter pw = new PrintWriter(new FileWriter(csvName))) {
            pw.println("seq,rtt_ms");
            for (Sample s : samples) {
                pw.printf(Locale.US, "%d,%.4f%n", s.seq, s.rttMs);
            }
        }

        System.out.println("\n=== KET QUA DO (" + proto.toUpperCase() + " - " + lossLabel + "% - lan " + runLabel + ") ===");
        System.out.printf("Da gui: %d goi | Da nhan: %d goi%n", totalPackets, receivedSeqs.size());
        System.out.printf("RTT trung binh : %.2f ms%n", avg);
        System.out.printf("RTT nho nhat   : %.2f ms%n", min);
        System.out.printf("RTT lon nhat   : %.2f ms%n", max);
        System.out.printf("So lan giat (>200ms): %d lan%n", stutterCount.get());
        System.out.printf("Ti le mat goi thuc te: %.2f%%%n", lossPct);
        System.out.println("Da luu log CSV : " + csvName);
    }

    private static void measureUdp(String host, int totalPackets, List<Sample> samples,
                                   Set<Integer> receivedSeqs, AtomicLong lastRecvNano,
                                   AtomicLong stutterCount) throws Exception {
        InetAddress addr = InetAddress.getByName(host);
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(500);

            Thread recvThread = new Thread(() -> {
                byte[] buf = new byte[Constants.UDP_BUFFER_SIZE];
                while (!socket.isClosed()) {
                    try {
                        DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                        socket.receive(pkt);
                        long now = System.nanoTime();
                        long gapNano = now - lastRecvNano.getAndSet(now);
                        if (!receivedSeqs.isEmpty() && gapNano / 1_000_000.0 > STUTTER_MS) {
                            stutterCount.incrementAndGet();
                        }

                        ByteBuffer bb = ByteBuffer.wrap(pkt.getData(), pkt.getOffset(), pkt.getLength());
                        bb.position(4); // bo 4 byte G041
                        bb.get();       // bo 1 byte type
                        bb.getInt();    // bo playerId
                        int seq = bb.getInt();
                        long sentAt = bb.getLong();
                        double rttMs = (now - sentAt) / 1_000_000.0;

                        if (receivedSeqs.add(seq)) {
                            samples.add(new Sample(seq, rttMs));
                        }
                    } catch (SocketTimeoutException ignored) {
                    } catch (IOException e) {
                        break;
                    }
                }
            }, "UDP-Measure-Recv");
            recvThread.start();

            long nextSend = System.nanoTime();
            long intervalNano = Constants.TICK_MS * 1_000_000L;

            for (int seq = 1; seq <= totalPackets; seq++) {
                ByteBuffer bb = ByteBuffer.allocate(Constants.UDP_POS_PACKET_SIZE);
                bb.put(Constants.MAGIC_BYTES);
                bb.put(Constants.UDP_POS);
                bb.putInt(1); // playerId gia lap khi do
                bb.putInt(seq);
                bb.putLong(System.nanoTime());
                bb.putShort((short) (seq % Constants.MAP_WIDTH));
                bb.putShort((short) 5);

                byte[] data = bb.array();
                socket.send(new DatagramPacket(data, data.length, addr, Constants.UDP_PORT));

                nextSend += intervalNano;
                long sleepNs = nextSend - System.nanoTime();
                if (sleepNs > 0) {
                    Thread.sleep(sleepNs / 1_000_000L, (int) (sleepNs % 1_000_000L));
                }
            }
            Thread.sleep(1000); // Cho cac goi cuoi kip ve
            socket.close();
            recvThread.join(1000);
        }
    }

    private static void measureTcp(String host, int totalPackets, List<Sample> samples,
                                   Set<Integer> receivedSeqs, AtomicLong lastRecvNano,
                                   AtomicLong stutterCount) throws Exception {
        try (Socket socket = new Socket(host, Constants.TCP_PORT)) {
            socket.setTcpNoDelay(true);
            DataInputStream dis = new DataInputStream(socket.getInputStream());
            DataOutputStream dos = new DataOutputStream(socket.getOutputStream());

            Thread recvThread = new Thread(() -> {
                byte[] buf = new byte[Constants.UDP_POS_PACKET_SIZE];
                while (!socket.isClosed()) {
                    try {
                        dis.readFully(buf);
                        long now = System.nanoTime();
                        long gapNano = now - lastRecvNano.getAndSet(now);
                        if (!receivedSeqs.isEmpty() && gapNano / 1_000_000.0 > STUTTER_MS) {
                            stutterCount.incrementAndGet();
                        }

                        ByteBuffer bb = ByteBuffer.wrap(buf);
                        bb.position(4 + 1 + 4);
                        int seq = bb.getInt();
                        long sentAt = bb.getLong();
                        double rttMs = (now - sentAt) / 1_000_000.0;

                        if (receivedSeqs.add(seq)) {
                            samples.add(new Sample(seq, rttMs));
                        }
                    } catch (IOException e) {
                        break;
                    }
                }
            }, "TCP-Measure-Recv");
            recvThread.start();

            long nextSend = System.nanoTime();
            long intervalNano = Constants.TICK_MS * 1_000_000L;

            for (int seq = 1; seq <= totalPackets; seq++) {
                ByteBuffer bb = ByteBuffer.allocate(Constants.UDP_POS_PACKET_SIZE);
                bb.put(Constants.MAGIC_BYTES);
                bb.put(Constants.UDP_POS);
                bb.putInt(1);
                bb.putInt(seq);
                bb.putLong(System.nanoTime());
                bb.putShort((short) (seq % Constants.MAP_WIDTH));
                bb.putShort((short) 5);

                dos.write(bb.array());
                dos.flush();

                nextSend += intervalNano;
                long sleepNs = nextSend - System.nanoTime();
                if (sleepNs > 0) {
                    Thread.sleep(sleepNs / 1_000_000L, (int) (sleepNs % 1_000_000L));
                }
            }
            Thread.sleep(1000);
            socket.close();
            recvThread.join(1000);
        }
    }
}
