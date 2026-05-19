package es.uned.scc.str.rt;

import javax.realtime.*;

public class PeriodicHello extends RealtimeThread {

    public PeriodicHello(PeriodicParameters pp) {
        super(null, pp);
    }

    public void run() {
        for (int i = 0; i < 30; i++) {
            System.out.println("Iteracion: " + i);
            waitForNextPeriod();
        }
    }

    public static void main(String[] args) {
        PeriodicParameters pp = new PeriodicParameters(null, new RelativeTime(500, 0), null, null, null, null);
        PeriodicHello ph = new PeriodicHello(pp);
        ph.start();
        try {
            ph.join();
        } catch (InterruptedException e) {
            e.printStackTrace();
        }
    }
}