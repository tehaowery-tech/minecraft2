package dev.mbcombat;

import java.util.Locale;

/** Повний опис власної зброї. Зберігається прямо в предметі (PDC), тому кожен предмет самодостатній. */
public final class WeaponSpec {
    public static final int TEXTURES = 60;
    /** CustomModelData = MODEL_BASE + номер текстури (1..60). */
    public static final int MODEL_BASE = 1000;

    public String name = "Нова зброя";
    public int model = 1;
    public double damage = 6.0;       // повна шкода удару (як у леза меча ~ 6)
    public double speed = 1.6;        // швидкість удару (як у меча 1.6, у сокири ~1.0)
    public double reach = 3.0;
    public double pierce = 0.0;
    public boolean twoHanded = false;
    public boolean sweep = true;      // true = дуга змаху, false = випад
    public boolean throwable = false;
    public double throwDamage = 8.0;
    public double throwSpeed = 2.5;
    public int throwCooldown = 30;
    public boolean brace = false;
    public double braceDamage = 1.8;
    public int braceCooldown = 60;

    public WeaponSpec copy() {
        WeaponSpec c = new WeaponSpec();
        c.name = name; c.model = model; c.damage = damage; c.speed = speed; c.reach = reach;
        c.pierce = pierce; c.twoHanded = twoHanded; c.sweep = sweep; c.throwable = throwable;
        c.throwDamage = throwDamage; c.throwSpeed = throwSpeed; c.throwCooldown = throwCooldown;
        c.brace = brace; c.braceDamage = braceDamage; c.braceCooldown = braceCooldown;
        return c;
    }

    /** Шаблон із секції weapons у config.yml. */
    public static WeaponSpec fromType(WeaponType t) {
        WeaponSpec s = new WeaponSpec();
        s.name = t.name;
        s.damage = Math.round(6.0 * t.damage * 2.0) / 2.0;
        s.speed = t.twoHanded ? 1.0 : 1.6;
        s.reach = t.reach;
        s.pierce = t.pierce;
        s.twoHanded = t.twoHanded;
        s.sweep = t.sweep;
        s.throwable = t.throwable;
        s.throwDamage = t.throwDamage;
        s.throwSpeed = t.throwSpeed;
        s.throwCooldown = t.throwCooldown;
        s.brace = t.brace;
        s.braceDamage = t.braceDamage;
        s.braceCooldown = t.braceCooldown;
        s.model = switch (t.id) {
            case "spear" -> 1;
            case "pike" -> 49;
            case "greatsword" -> 25;
            case "greataxe" -> 39;
            case "javelin" -> 5;
            default -> 1;
        };
        return s;
    }

    public WeaponType toType() {
        return new WeaponType("custom", name, 1.0, reach, pierce, twoHanded, sweep, throwable,
                throwDamage, throwSpeed, throwCooldown, brace, braceDamage, braceCooldown);
    }

    public String serialize() {
        return String.format(Locale.ROOT,
                "m=%d;d=%.2f;s=%.2f;r=%.2f;p=%.2f;tw=%d;sw=%d;th=%d;td=%.2f;ts=%.2f;tc=%d;br=%d;bd=%.2f;bc=%d",
                model, damage, speed, reach, pierce, twoHanded ? 1 : 0, sweep ? 1 : 0, throwable ? 1 : 0,
                throwDamage, throwSpeed, throwCooldown, brace ? 1 : 0, braceDamage, braceCooldown);
    }

    public static WeaponSpec parse(String text) {
        WeaponSpec s = new WeaponSpec();
        for (String part : text.split(";")) {
            int eq = part.indexOf('=');
            if (eq < 0) continue;
            String k = part.substring(0, eq);
            String v = part.substring(eq + 1);
            try {
                switch (k) {
                    case "m" -> s.model = Integer.parseInt(v);
                    case "d" -> s.damage = Double.parseDouble(v);
                    case "s" -> s.speed = Double.parseDouble(v);
                    case "r" -> s.reach = Double.parseDouble(v);
                    case "p" -> s.pierce = Double.parseDouble(v);
                    case "tw" -> s.twoHanded = v.equals("1");
                    case "sw" -> s.sweep = v.equals("1");
                    case "th" -> s.throwable = v.equals("1");
                    case "td" -> s.throwDamage = Double.parseDouble(v);
                    case "ts" -> s.throwSpeed = Double.parseDouble(v);
                    case "tc" -> s.throwCooldown = Integer.parseInt(v);
                    case "br" -> s.brace = v.equals("1");
                    case "bd" -> s.braceDamage = Double.parseDouble(v);
                    case "bc" -> s.braceCooldown = Integer.parseInt(v);
                    default -> { }
                }
            } catch (NumberFormatException ignored) {
                // пошкоджене поле лишається типовим
            }
        }
        return s;
    }
}
