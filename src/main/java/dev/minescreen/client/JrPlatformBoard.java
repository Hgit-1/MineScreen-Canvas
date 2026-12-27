package dev.minescreen.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

import dev.minescreen.client.traffic.CreateTrainScheduleService;
import dev.minescreen.client.traffic.JrLcdStyle;
import dev.minescreen.client.traffic.TrafficTemplateRepository.SceneElement;
import dev.minescreen.client.traffic.TrafficTemplateRepository.Template;

/** Wide hanging departure signs, independent of the E235 passenger display. */
final class JrPlatformBoard {
    static final String LAYOUT = "builtin_jr_platform";
    static final int WIDTH = 1280, HEIGHT = 320;
    static final int BLACK = 0xFF090A0E;
    private static final int WHITE = 0xFFF8FAFF, GREEN = 0xFF9BD84B, YELLOW = 0xFFFFE858;
    private static final int RED = 0xFFE63732, GRAY = 0xFF444950;
    private static final Pattern TRACK = Pattern.compile("\\|P:([0-9]{0,3}[A-Za-z]?)([<>])$");
    private static final Pattern STATION_CODE = Pattern.compile("^([A-Z]{2,3})([0-9]{2})\\s+(.+)$");
    private static final LinkedHashMap<Board, Template> CACHE = new LinkedHashMap<>(24, 0.75F, true);
    private final List<SceneElement> elements = new ArrayList<>();
    private final int x;

    /** The optional suffix stays in the existing synced line field, never in the Create binding. */
    record Sign(String line, String number, boolean right) {
        static Sign decode(String raw) {
            var match = TRACK.matcher(raw);
            return match.find() ? new Sign(raw.substring(0, match.start()), match.group(1), match.group(2).equals(">"))
                    : new Sign(raw, "", false);
        }

        String encode() {
            return number.isBlank() && !right ? line : line + "|P:" + number + (right ? ">" : "<");
        }

        Sign at(String station) {
            if (!number.isBlank() || !CreateTrainScheduleService.hasExplicitPlatformSuffix(station)) return this;
            return new Sign(line, CreateTrainScheduleService.extractPlatformLabel(station, 1), right);
        }
    }

    record Service(String type, String destination, String time, int cars) {}

    /** Stops are in travel order, ending at this platform. Icons mark known stations or inbound legs. */
    record Position(String station, boolean stopped) {}
    record Board(JrLcdStyle page, Sign sign, String direction, String station, List<Service> services,
            List<String> inbound, List<Position> positions, String notice, String transfers, boolean approaching) {
        Board {
            services = List.copyOf(services);
            inbound = List.copyOf(inbound);
            positions = List.copyOf(positions);
        }
    }

    private JrPlatformBoard(boolean right) {
        x = right ? 24 : 250;
    }

    static String eta(CreateTrainScheduleService.Departure departure) {
        if (departure.waitingForSignal()) return "信号待ち";
        if (!departure.etaKnown()) return "—";
        if (departure.dwelling()) return "停車中";
        return "約 " + (1 + (departure.etaTicks() - 1) / 1200) + " 分後";
    }

    /** Null means the train cannot be placed on this approach. Empty means this is its next stop. */
    static List<String> inbound(String target, List<String> stops, String station) {
        if (target.isBlank() || station.isBlank()) return null;
        if (target.equalsIgnoreCase(station)) return List.of();
        var route = new ArrayList<String>();
        route.add(target);
        for (String stop : stops) {
            if (stop.isBlank() || stop.startsWith("~")) continue;
            if (stop.equalsIgnoreCase(station)) return List.copyOf(route);
            if (!stop.equalsIgnoreCase(route.getLast())) route.add(stop);
        }
        return null;
    }

    static LcdBoard.Data formatStations(LcdBoard.Data raw, UnaryOperator<String> format) {
        String[] destinations = raw.destination().split("[;；]", 2);
        for (int i = 0; i < destinations.length; i++) destinations[i] = format.apply(destinations[i].trim());
        return new LcdBoard.Data(raw.line(), String.join(";", destinations), format.apply(raw.from()),
                format.apply(raw.next()), raw.eta(), raw.notice(), raw.lead(), raw.transfers());
    }

    static Template manual(JrLcdStyle style, LcdBoard.Data data, Sign sign, long ticks) {
        String transfers = String.join("・", new JrTransfers(data.notice(), data.transfers()).at(data.from()));
        if (JrLcdPages.sampleRoute(data)) {
            boolean rapid = style == JrLcdStyle.ROUTE;
            boolean local = style == JrLcdStyle.TIME;
            String line = rapid ? "JC 中央線（快速）" : local ? "JB 総武線（各駅停車）" : "JY 山手線（内回り）";
            String direction = rapid ? "新宿・立川・高尾方面" : local ? "小岩・市川・西船橋・船橋・千葉方面" : "品川・東京・上野方面";
            var rows = rapid ? List.of(new Service("快速", "高尾", "13:50", 12), new Service("中央特快", "大月", "13:57", 12))
                    : local ? List.of(new Service("各駅停車", "JB39 千葉", "13:50", 10),
                            new Service("各駅停車", "JB33 津田沼", "13:55", 10))
                    : List.of(new Service("山手線", "品川・東京方面", "約 3 分後", 11));
            var sample = new Sign(line, sign.number().isBlank() ? "2" : sign.number(), sign.right());
            return resolve(new Board(style, sample, direction, data.from(), rows, List.of("恵比寿", "目黒", "五反田"),
                    List.of(new Position("恵比寿", true), new Position("大崎", false)),
                    style == JrLcdStyle.PLATFORM ? "大雨の影響で、一部の列車に遅れが出ています。" : "",
                    style == JrLcdStyle.PLATFORM ? "" : transfers, false), ticks);
        }
        String[] times = data.eta().split("[;；]", 2);
        String[] destinations = data.destination().split("[;；]", 2);
        var rows = new ArrayList<Service>();
        String service = sign.line().trim().replaceFirst("^[A-Z]{1,3}\\s+", "");
        int detail = service.indexOf('（');
        if (detail > 0 && service.endsWith("）")) {
            boolean doubleRow = style == JrLcdStyle.TIME || style == JrLcdStyle.ROUTE
                    || style == JrLcdStyle.AUTO && destinations.length > 1;
            service = doubleRow ? service.substring(detail + 1, service.length() - 1) : service.substring(0, detail);
        }
        for (int i = 0; i < destinations.length; i++) {
            if (destinations[i].isBlank()) continue;
            rows.add(new Service(service, destinations[i].trim(), i < times.length ? times[i].trim() : "", 0));
        }
        String terminal = STATION_CODE.matcher(destinations[0].trim()).replaceFirst("$3");
        String direction = data.next().isBlank() || data.next().equals(terminal) ? terminal
                : terminal.isBlank() ? data.next() : data.next() + "・" + terminal;
        if (data.next().endsWith("方面")) direction = data.next();
        return resolve(new Board(style, sign, direction, data.from(), rows, List.of(), List.of(),
                data.notice(), transfers, false), ticks);
    }

    static Template resolve(Board board, long ticks) {
        JrLcdStyle page = board.page();
        if (page == JrLcdStyle.AUTO) {
            boolean two = board.services().size() > 1;
            boolean diagram = !board.inbound().isEmpty() || !board.positions().isEmpty();
            boolean message = !board.notice().isBlank() || !board.transfers().isBlank();
            int phase = (int) (ticks / 100 % (two && diagram && message ? 3 : 2));
            if (board.approaching()) page = JrLcdStyle.RING;
            else if (two && (phase == 0 || !diagram && !message)) page = JrLcdStyle.TIME;
            else if (message && (!diagram || phase == (two ? 2 : 1))) page = JrLcdStyle.PLATFORM;
            else page = JrLcdStyle.NEXT;
        }
        var key = new Board(page, board.sign(), board.direction(), board.station(), board.services(),
                board.inbound(), board.positions(), board.notice(), board.transfers(), board.approaching());
        Template result = CACHE.get(key);
        if (result == null) {
            result = new JrPlatformBoard(key.sign().right()).draw(key);
            if (CACHE.size() >= 24) CACHE.pollFirstEntry();
            CACHE.put(key, result);
        }
        return result;
    }

    private Template draw(Board board) {
        var sign = board.sign();
        String line = sign.line().trim();
        String[] parts = line.split("\\s+", 2);
        boolean coded = parts[0].matches("[A-Za-z]{1,3}");
        String code = coded ? parts[0] : "JR";
        int accent = switch (code) {
            case "JC" -> 0xFFFF8021;
            case "JB" -> YELLOW;
            case "JK" -> 0xFF40BBF1;
            default -> GREEN;
        };
        int numberX = sign.right() ? 1040 : 10;
        rect(0, 0, WIDTH, HEIGHT, 0xFF18191E);
        rect(x, 24, 1006, 272, BLACK);
        text(numberX + 115, 24, 257, sign.number().isBlank() ? "—" : sign.number(), 194, WHITE, "center");
        rect(x, 24, 1006, 85, 0xFF353840);
        rect(x + 14, 34, 68, 64, accent);
        rect(x + 19, 39, 58, 54, WHITE);
        text(x + 48, 46, 36, code, 52, BLACK, "center");
        String title = coded && parts.length > 1 ? parts[1] : line;
        int detail = title.indexOf('（');
        if (board.page() == JrLcdStyle.TIME && detail > 0) {
            text(x + 100, 27, 36, title.substring(0, detail), 192, WHITE, "left");
            text(x + 90, 66, 32, title.substring(detail), 204, WHITE, "left");
            text(x + 978, 38, 48, board.direction(), 652, WHITE, "right");
        } else {
            text(x + 99, 36, 50, title.isBlank() ? board.station() : title, 387, WHITE, "left");
            text(x + 978, 36, 50, board.direction(), 452, WHITE, "right");
        }
        rect(x, 108, 1006, 2, 0xFFABB0B8);
        rect(x + 12, 201, 982, 2, GRAY);
        if (board.services().isEmpty()) {
            text(x + 502, 124, 53, "現在、列車の案内はありません", 956, WHITE, "center");
            footer(board, accent);
        } else {
            boolean express = board.page() == JrLcdStyle.ROUTE;
            boolean doubleRow = express || board.page() == JrLcdStyle.TIME;
            if (board.page() == JrLcdStyle.RING) {
                train(x + 100, 134, YELLOW);
                train(x + 911, 134, YELLOW);
                text(x + 503, 117, 69, "電車がまいります", 704, YELLOW, "center");
            } else row(board.services().getFirst(), 110, doubleRow, express, accent);
            if (doubleRow && board.services().size() > 1) row(board.services().get(1), 203, true, express, accent);
            else footer(board, accent);
        }
        Template t = board.page().template;
        return new Template(t.id(), t.name(), BLACK, WHITE, accent, LAYOUT, null, null,
                List.copyOf(elements), t.textSequence(), t.metadata());
    }

    private void row(Service service, int y, boolean doubleRow, boolean express, int accent) {
        String type = service.type();
        if (doubleRow) {
            int color = type.contains("特快") ? 0xFF2168B6 : express ? 0xFFD84725 : GRAY;
            rect(x + 13, y + 12, 228, 67, color);
            text(x + 127, y + 16, 55, type, 209, WHITE, "center");
        } else text(x + 18, y + 14, 58, type, 265, accent, "left");
        text(x + 414, y + 5, 76, service.time(), 264, service.time().contains("分") ? YELLOW : WHITE, "center");
        boolean cars = express && service.cars() > 0;
        var match = STATION_CODE.matcher(service.destination());
        boolean badge = match.matches();
        if (badge) {
            rect(x + 573, y + 14, 62, 62, accent);
            rect(x + 578, y + 19, 52, 52, WHITE);
            text(x + 604, y + 20, 22, match.group(1), 46, BLACK, "center");
            text(x + 604, y + 42, 27, match.group(2), 46, BLACK, "center");
        }
        int inset = badge ? 76 : 0;
        text(x + 576 + inset, y + 12, 60, badge ? match.group(3) : service.destination(),
                (cars ? 278 : 410) - inset, WHITE, "left");
        if (cars) text(x + 985, y + 23, 41, service.cars() + "両", 112, WHITE, "right");
    }

    private void footer(Board board, int accent) {
        String message = board.notice();
        if (board.page() == JrLcdStyle.PLATFORM || board.inbound().isEmpty() && board.positions().isEmpty()
                && (!message.isBlank() || !board.transfers().isBlank())) {
            if (!board.transfers().isBlank() && board.page() != JrLcdStyle.RING) {
                String transfer = "お乗り換え  " + board.transfers();
                if (message.isBlank()) {
                    text(x + 503, 220, 49, transfer, 951, accent, "center");
                    return;
                }
                message += "　　" + transfer;
            }
            if (message.isBlank()) message = "黄色い線の内側までお下がりください";
            for (int i = 0; i < 12; i++) {
                int color = 0xFFE90030 - i * 0x120003;
                rect(x + 4 * i, 204, 4, 92, color);
                rect(x + 1002 - 4 * i, 204, 4, 92, color);
            }
            text(x + 53, 217, 58, message, 900, YELLOW, "marquee");
            return;
        }
        int count = Math.min(3, board.inbound().size());
        rect(x, 263, 1006, 4, WHITE);
        for (int i = 0; i <= count; i++) {
            boolean here = i == count;
            String name = here ? board.station() : board.inbound().get(board.inbound().size() - count + i);
            int cx = count == 0 ? x + 503 : x + 117 + i * 772 / count;
            int half = count == 0 ? 205 : 95;
            rect(cx - half, 241, half * 2, 48, WHITE);
            rect(cx - half + 3, 244, half * 2 - 6, 42, here ? RED : 0xFF141722);
            String label = here ? count == 0 && !name.isBlank() ? "当駅  " + name : "当駅" : name;
            text(cx, 245, 35, label, 2 * half - 15, WHITE, "center");
            for (var position : board.positions()) {
                if (name.isBlank() || !position.station().equalsIgnoreCase(name)) continue;
                int px = position.stopped() ? cx : count == 0 ? x + 190 : i > 0 ? cx - 386 / count : cx - 56;
                train(px, 207, accent);
            }
        }
    }

    private void train(int cx, int y, int stripe) {
        rect(cx - 48, y, 96, 28, WHITE);
        for (int j = 0; j < 6; j++) rect(cx - 44 + j * 15, y + 4, 11, 11, GRAY);
        rect(cx - 48, y + 17, 96, 7, stripe);
        for (int dx : new int[]{-36, 26}) rect(cx + dx, y + 28, 10, 4, WHITE);
    }

    private void rect(int x, int y, int width, int height, int color) {
        elements.add(new SceneElement("rect", (double) x / WIDTH, (double) y / HEIGHT, 0, 0,
                (double) width / WIDTH, (double) height / HEIGHT, 0, color, 1, 0, "", "left", false, false));
    }

    private void text(int x, int y, int size, String value, int width, int color, String align) {
        if (value.isBlank()) return;
        elements.add(new SceneElement("text", (double) x / WIDTH, (double) y / HEIGHT, 0, 0, 0, 0,
                (double) width / WIDTH, color, size / 36F, 0, value, align, false, size < 75));
    }
}
