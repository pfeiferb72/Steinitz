package at.steinitz.rl;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/** Minimaler HTTP-Server (nur Loopback) mit Live-Dashboard der Trainingsmetriken (S-05). Keine externen Abhängigkeiten. */
public final class MetricsServer implements AutoCloseable {
    private final HttpServer server;
    private final List<Trainer.Metrics> history;

    public MetricsServer(int port, List<Trainer.Metrics> history) throws IOException {
        this.history = history;
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        server.createContext("/metrics.json", this::json);
        server.createContext("/", this::page);
        server.start();
    }

    public int port() { return server.getAddress().getPort(); }

    private void send(HttpExchange ex, String type, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", type + "; charset=utf-8");
        ex.sendResponseHeaders(200, b.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(b); }
    }

    private void json(HttpExchange ex) throws IOException {
        StringBuilder sb = new StringBuilder("[");
        synchronized (history) {
            for (int i = 0; i < history.size(); i++) {
                Trainer.Metrics m = history.get(i);
                if (i > 0) sb.append(',');
                sb.append(String.format(Locale.ROOT,
                        "{\"gen\":%d,\"games\":%d,\"samples\":%d,\"trainLoss\":%.6f,\"validLoss\":%.6f,\"elo\":%.1f,\"err\":%.1f,\"accepted\":%b,\"cum\":%.1f}",
                        m.generation(), m.games(), m.samples(), m.trainLoss(), m.validLoss(), m.eloDelta(), m.eloError(), m.accepted(), m.cumulativeElo()));
            }
        }
        send(ex, "application/json", sb.append(']').toString());
    }

    private void page(HttpExchange ex) throws IOException {
        send(ex, "text/html", PAGE);
    }

    @Override public void close() { server.stop(0); }

    private static final String PAGE = """
            <!DOCTYPE html><html lang="de"><head><meta charset="utf-8"><title>Steinitz – RL-Training</title>
            <style>
            body{font-family:system-ui,sans-serif;margin:0;background:#14110f;color:#efe7da}
            header{padding:20px 28px;border-bottom:1px solid #3a3129}
            h1{margin:0;font-size:22px;letter-spacing:.12em} .sub{color:#b9a88f;font-size:13px}
            main{display:grid;grid-template-columns:1fr 1fr;gap:20px;padding:24px 28px}
            .card{background:#1f1a16;border:1px solid #3a3129;border-radius:10px;padding:16px}
            h2{font-size:14px;margin:0 0 10px;color:#d8c39f;font-weight:600}
            table{width:100%;border-collapse:collapse;font-size:13px} td,th{padding:6px;border-bottom:1px solid #3a3129;text-align:right}
            th:first-child,td:first-child{text-align:left} .ok{color:#8fd18f} .no{color:#d98c7a}
            svg{width:100%;height:220px}
            </style></head><body>
            <header><h1>&#9818; STEINITZ</h1><div class="sub">Reinforcement-Learning-Dashboard · aktualisiert alle 3 s</div></header>
            <main>
            <div class="card"><h2>Verlust (Train / Validierung)</h2><svg id="loss"></svg></div>
            <div class="card"><h2>Elo kumuliert (übernommene Generationen)</h2><svg id="elo"></svg></div>
            <div class="card" style="grid-column:1/3"><h2>Generationen</h2><table id="tbl"></table></div>
            </main>
            <script>
            function line(svg, series, colors){
              const W=svg.clientWidth||500,H=220,P=34; let all=series.flat(); if(!all.length){svg.innerHTML='';return;}
              let mn=Math.min(...all),mx=Math.max(...all); if(mn===mx){mn-=1;mx+=1;}
              const n=Math.max(...series.map(s=>s.length)); const x=i=>P+(W-2*P)*(n<2?0.5:i/(n-1)); const y=v=>H-P-(H-2*P)*(v-mn)/(mx-mn);
              let h=`<line x1="${P}" y1="${H-P}" x2="${W-P}" y2="${H-P}" stroke="#5a4c3f"/><text x="4" y="${y(mx)+4}" fill="#b9a88f" font-size="11">${mx.toFixed(3)}</text><text x="4" y="${y(mn)+4}" fill="#b9a88f" font-size="11">${mn.toFixed(3)}</text>`;
              series.forEach((s,k)=>{h+=`<polyline fill="none" stroke="${colors[k]}" stroke-width="2" points="${s.map((v,i)=>x(i)+','+y(v)).join(' ')}"/>`;
                s.forEach((v,i)=>h+=`<circle cx="${x(i)}" cy="${y(v)}" r="3" fill="${colors[k]}"/>`);});
              svg.innerHTML=h;
            }
            async function tick(){
              const d=await (await fetch('metrics.json')).json();
              line(document.getElementById('loss'),[d.map(m=>m.trainLoss),d.map(m=>m.validLoss)],['#d8a64a','#7fb2d9']);
              line(document.getElementById('elo'),[d.map(m=>m.cum)],['#8fd18f']);
              let t='<tr><th>Gen</th><th>Partien</th><th>Stellungen</th><th>Train</th><th>Valid</th><th>Elo-Δ</th><th>Status</th></tr>';
              d.forEach(m=>t+=`<tr><td>${m.gen}</td><td>${m.games}</td><td>${m.samples}</td><td>${m.trainLoss.toFixed(4)}</td><td>${m.validLoss.toFixed(4)}</td><td>${m.elo.toFixed(1)} ± ${m.err.toFixed(1)}</td><td class="${m.accepted?'ok':'no'}">${m.accepted?'übernommen':'verworfen'}</td></tr>`);
              document.getElementById('tbl').innerHTML=t;
            }
            tick(); setInterval(tick,3000);
            </script></body></html>
            """;
}
