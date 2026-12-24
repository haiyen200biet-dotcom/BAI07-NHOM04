package common;

import java.nio.charset.StandardCharsets;

public final class Constants {
    private Constants() {}

    public static final int GROUP_ID = 4;
    public static final int TCP_PORT = 6000 + 10 * GROUP_ID; // 6040
    public static final int UDP_PORT = TCP_PORT + 1;         // 6041
    public static final String MAGIC_STR = "G041";
    public static final byte[] MAGIC_BYTES = MAGIC_STR.getBytes(StandardCharsets.US_ASCII);
    public static final int LOSS_RATE_PCT = 5 * ((GROUP_ID % 3) + 1); // 10%

    public static final String DEFAULT_SERVER_HOST = "127.0.0.1";
    public static final int UPDATE_HZ = 20;
    public static final int TICK_MS = 1000 / UPDATE_HZ; // 50 ms
    public static final int MAP_WIDTH = 20;
    public static final int MAP_HEIGHT = 15;
    public static final int WIN_SCORE = 10;

    public static final byte TCP_LOGIN = 0x01;
    public static final byte TCP_LOGIN_OK = 0x02;
    public static final byte TCP_LOGIN_ERR = 0x03;
    public static final byte TCP_CHAT = 0x04;
    public static final byte TCP_SCORE_UPDATE = 0x05;
    public static final byte TCP_GAME_OVER = 0x06;

    public static final byte UDP_POS = 0x10;
    public static final byte UDP_STATE = 0x11;

    public static final int UDP_POS_PACKET_SIZE = 25;
    public static final int UDP_BUFFER_SIZE = 1024;
}