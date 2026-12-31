package pl.gildie;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

public final class Gildia {
    final String tag;
    String nazwa;
    String id = UUID.randomUUID().toString(); // staly, zeby nowa gildia z tym samym TAG-iem nie przejela dzialek
    UUID lider;
    final Set<UUID> czlonkowie = new LinkedHashSet<>(); // razem z liderem i oficerami
    final Set<UUID> oficerowie = new LinkedHashSet<>();
    long bank;
    boolean ogien; // czy czlonkowie moga sie ranic
    String dom;    // swiat;x;y;z;yaw;pitch

    Gildia(String tag, String nazwa, UUID lider) {
        this.tag = tag;
        this.nazwa = nazwa;
        this.lider = lider;
        czlonkowie.add(lider);
    }

    boolean zarzadza(UUID id) {
        return lider.equals(id) || oficerowie.contains(id);
    }
}
