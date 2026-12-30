/*
 * module status:
 * - a module is set "online" as soon as one of its requests succeeds (the esp32
 *   sends GETCONFIG every minute, which acts as a heartbeat)
 * - it is set "offline" when its connection ends (socket closed) or when nothing
 *   was received for MODULE_TIMEOUT_MS (module unplugged, wifi lost...)
 * - only the thread that currently owns a module can set it offline, so a module
 *   that reconnects before its old connection times out is never marked offline
 *   by mistake
 * - the timeout only applies to connections that identified a module, so the
 *   analysis server (no key) is never disconnected for being idle
 */

import org.bson.types.ObjectId;

import java.io.*;
import java.net.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

class ThreadServer extends Thread {

    // a module must send something within this delay (GETCONFIG is sent every 60 s)
    // if nothing is received for this long, the connection is closed and the module is marked offline
    private static final int MODULE_TIMEOUT_MS = 120000;

    // minimum delay between two status writes for the same module
    private static final long STATUS_WRITE_INTERVAL_MS = 30000;

    // module key -> thread currently connected for this module
    private static final Map<String, ThreadServer> activeModules = new ConcurrentHashMap<>();

    BufferedReader br;
    PrintStream ps;
    Socket sock;
    DataExchanger exchanger;
    int idThread;

    // key of the module using this connection (null until a request succeeds with a key)
    private String moduleKey = null;
    private long lastStatusWrite = 0;

    public ThreadServer(int idThread, Socket sock, DataExchanger data) {
        this.sock = sock;
        this.idThread = idThread;
        this.exchanger = data;
    }

    public void run() {

        try {
            br = new BufferedReader(new InputStreamReader(sock.getInputStream()));
            ps = new PrintStream(sock.getOutputStream());
        } catch (IOException e) {
            System.err.println("Thread " + idThread + ": cannot create streams. Aborting.");
            closeSocket();
            return;
        }

        try {
            requestLoop();
        } finally {
            // whatever the reason the loop ended, the module is no longer connected
            markOffline();
            closeSocket();
        }

        System.out.println("end of thread " + idThread);
    }

    public void requestLoop() {

        String req = "";
        String idReq;
        String[] reqParts;

        try {
            while (true) {
                req = br.readLine();
                System.out.println("reçu: [" + req + "]");
                if ((req == null) || (req.isEmpty())) {
                    break;
                }

                reqParts = req.split(" ");
                idReq = reqParts[0];

                if ("AUTOREGISTER".equals(idReq)) {
                    requestAutoRegister(reqParts);
                } else if ("STOREMEASURE".equals(idReq)) {
                    requestStoreMeasure(reqParts);
                } else if ("STOREANALYSIS".equals(idReq)) {
                    requestStoreAnalysis(reqParts);
                } else if ("GETCONFIG".equals(idReq)) {
                    requestGetConfig(reqParts);
                } else {
                    ps.println("ERR unknown command");
                }
            }
            System.out.println("end of request loop");
        } catch (SocketTimeoutException e) {
            System.out.println("thread " + idThread + ": nothing received for "
                    + MODULE_TIMEOUT_MS + " ms, closing the connection");
        } catch (IOException e) {
            System.out.println("problem with receiving request: " + e.getMessage());
        }
    }

    protected void requestAutoRegister(String[] params) throws IOException {

        System.out.println("processing request AUTO REGISTER");

        if (params.length < 5) {
            ps.println("ERR invalid number of parameters");
            return;
        }

        List<String> lst = new ArrayList<>();

        for (int i = 2; i < params.length - 2; i++) {
            lst.add(params[i]);
        }

        double longitude;
        double latitude;

        try {
            longitude = Double.parseDouble(params[params.length - 2]);
            latitude = Double.parseDouble(params[params.length - 1]);
            System.out.println("UC : " + params[1]);
            System.out.println("CHIPSETS : " + lst);
            System.out.println("LONGITUDE : " + longitude);
            System.out.println("LATITUDE : " + latitude);

            if (longitude < -180 || longitude > 180 ||
                    latitude < -90 || latitude > 90) {
                ps.println("ERR coordinates out of range");
                return;
            }

        } catch (NumberFormatException e) {
            ps.println("ERR invalid coordinates");
            return;
        }

        String answer = exchanger.getHttpDriver()
                .autoRegisterModule(params[1], lst, longitude, latitude);

        System.out.println(answer);
        ps.println(answer);

        // the answer is "OK name,shortName,key": the key is the last field
        if (isOk(answer)) {
            int lastComma = answer.lastIndexOf(',');
            if (lastComma >= 0) {
                markOnline(answer.substring(lastComma + 1).trim());
            }
        }
    }


    protected void requestStoreMeasure(String[] params) throws IOException {
        System.out.println("processing request STORE MEASURE");

        String answer;

        if (params.length == 4) {
            // add the current server date
            String date = java.time.LocalDateTime.now().toString();

            answer = exchanger.getHttpDriver().saveMeasure(
                    params[1], date, params[2], params[3]
            );

        } else if (params.length == 5) {
            // use the date provided by the client
            answer = exchanger.getHttpDriver().saveMeasure(
                    params[1], params[2], params[3], params[4]
            );

        } else {
            ps.println("ERR invalid number of parameters");
            return;
        }

        System.out.println(answer);
        ps.println(answer);

        // the module key is always the last parameter
        if (isOk(answer)) {
            markOnline(params[params.length - 1]);
        }
    }

    protected void requestStoreAnalysis(String[] params) throws IOException {
        System.out.println("processing request STORE ANALYSIS");

        if (params.length != 4) {
            ps.println("ERR invalid number of parameters");
            return;
        }
        // (un)comment to choose direct mongo access or through the node API
        String answer = exchanger.getMongoDriver().saveAnalysis(params[1], params[2], params[3]);
        //String answer = exchanger.getHttpDriver().saveAnalysis(params[1], params[2], params[3]);
        System.out.println(answer);
        ps.println(answer);
    }

    protected void requestGetConfig(String[] params) throws IOException {
        System.out.println("processing request GET CONFIG");

        if (params.length != 2) {
            ps.println("ERR invalid number of parameters");
            return;
        }

        // the config (send interval) is owned by the api, like the other module data
        String answer = exchanger.getHttpDriver().getConfig(params[1]);
        System.out.println(answer);
        ps.println(answer);

        // a valid key means the module is alive (heartbeat every minute)
        if (isOk(answer)) {
            markOnline(params[1]);
        }
    }

    // true if the server answered a request successfully
    private boolean isOk(String answer) {
        return answer != null && answer.startsWith("OK");
    }

    // set the module online and refresh its last seen date (called after a successful request)
    private void markOnline(String key) {
        if (key == null || key.isEmpty()) {
            return;
        }

        long now = System.currentTimeMillis();

        if (!key.equals(moduleKey)) {
            // this connection now owns the module (an older connection for it becomes stale)
            markOffline();
            moduleKey = key;
            activeModules.put(key, this);
            enableModuleTimeout();
        } else if (now - lastStatusWrite < STATUS_WRITE_INTERVAL_MS) {
            // already marked online very recently, avoid useless database writes
            return;
        }

        lastStatusWrite = now;
        exchanger.getHttpDriver().setModuleStatus(key, "online");
    }

    // set the module offline, only if this thread is still the one connected for it
    private void markOffline() {
        if (moduleKey == null) {
            return;
        }

        if (activeModules.remove(moduleKey, this)) {
            exchanger.getHttpDriver().setModuleStatus(moduleKey, "offline");
            exchanger.getHttpDriver().createModuleOfflineAlert(moduleKey);
        }

        moduleKey = null;
    }

    // a module that stays silent is considered gone (cable unplugged, wifi lost...)
    private void enableModuleTimeout() {
        try {
            sock.setSoTimeout(MODULE_TIMEOUT_MS);
        } catch (SocketException e) {
            System.err.println("thread " + idThread + ": cannot set socket timeout: " + e.getMessage());
        }
    }

    private void closeSocket() {
        try {
            sock.close();
        } catch (IOException e) {
            // nothing more to do, the connection is over anyway
        }
    }

}