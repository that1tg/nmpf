package io.github.that1tg.nmpflib.internal;

import io.github.that1tg.nmpflib.NmpfException;
import java.io.IOException;
import java.net.*;
import java.util.concurrent.TimeUnit;

final class DatagramSupport {
    private DatagramSupport() {}

    static byte[] exchange(InetAddress host, byte[] request, int timeout) throws NmpfException {
        return exchangeRetry(host, request, timeout, 1, 3, Math.max(250, timeout));
    }

    static byte[] exchangePcp(InetAddress host, byte[] request, int timeout) throws NmpfException {
        return exchangeRetry(host, request, timeout, 2, 4, Math.max(1000, timeout));
    }

    static byte[] exchangeNatPmp(InetAddress host, byte[] request, int timeout) throws NmpfException {
        return exchangeRetry(host, request, timeout, 0, 6, 250);
    }

    private static byte[] exchangeRetry(InetAddress host, byte[] request, int timeout,
            int version, int attempts, int initialWait) throws NmpfException {
        try (DatagramSocket socket=new DatagramSocket()) {
            socket.connect(host, 5351);
            int expected = (request[1] & 255) + 128;
            int wait = Math.max(1, initialWait);
            SocketTimeoutException last = null;
            for (int attempt=0; attempt<attempts; attempt++) {
                socket.setSoTimeout(wait);
                socket.send(new DatagramPacket(request, request.length));
                long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(wait);
                do {
                    byte[] data=new byte[1024];
                    DatagramPacket packet=new DatagramPacket(data,data.length);
                    try {
                        socket.receive(packet);
                        byte[] response=java.util.Arrays.copyOfRange(packet.getData(),packet.getOffset(),
                                packet.getOffset()+packet.getLength());
                        if (response.length>=2 && (response[0]&255)==version
                                && (response[1]&255)==expected) return response;
                    } catch (SocketTimeoutException e) { last=e; break; }
                } while (System.nanoTime()<deadline);
                wait = Math.min(wait*2, Math.max(wait, timeout));
            }
            throw new NmpfException("Gateway response timeout after protocol retransmissions",last);
        } catch (NmpfException e) {
            throw e;
        } catch (IOException e) {
            throw new NmpfException("Gateway UDP failed",e);
        }
    }

    static InetAddress localAddress(InetAddress gateway) throws NmpfException {
        try (DatagramSocket socket=new DatagramSocket()) {
            socket.connect(gateway, 5351);
            InetAddress local=socket.getLocalAddress();
            if (local == null || local.isAnyLocalAddress()) throw new IOException("No route");
            return local;
        } catch (IOException e) {
            throw new NmpfException("Local gateway address unavailable", e);
        }
    }
    static int u16(byte[] b,int i) { return (b[i]&255)<<8 | b[i+1]&255; }
    static long u32(byte[] b,int i) {
        return (long)(b[i]&255)<<24 | (long)(b[i+1]&255)<<16 | (long)(b[i+2]&255)<<8 | b[i+3]&255L;
    }
    static void put16(byte[] b,int i,int n) { b[i]=(byte)(n>>>8); b[i+1]=(byte)n; }
    static void put32(byte[] b,int i,long n) {
        b[i]=(byte)(n>>>24); b[i+1]=(byte)(n>>>16); b[i+2]=(byte)(n>>>8); b[i+3]=(byte)n;
    }
    static void result(int code,String name) throws NmpfException {
        if (code != 0) throw new NmpfException(name + " result " + code);
    }
}
