package dev.mbcombat;

/** Тип зброї з секції weapons у config.yml. Видається предмету командою /mbcombat weapon. */
public final class WeaponType {
    public final String id;
    public final String name;
    public final double damage;       // множник шкоди
    public final double reach;        // дальність удару (блоки), ванільна = 3
    public final double pierce;       // додаткове пробиття броні (0..1)
    public final boolean twoHanded;
    public final boolean sweep;       // true = дуга змаху, false = випад (спис, піка)
    public final boolean throwable;
    public final double throwDamage;
    public final double throwSpeed;
    public final int throwCooldown;
    public final boolean brace;          // можна виставити перед собою (ПКМ) і протикати розбігом
    public final double braceDamage;     // базовий множник шкоди удару розбігу
    public final int braceCooldown;      // перезарядка удару розбігу (тіки)

    public WeaponType(String id, String name, double damage, double reach, double pierce,
                      boolean twoHanded, boolean sweep, boolean throwable,
                      double throwDamage, double throwSpeed, int throwCooldown,
                      boolean brace, double braceDamage, int braceCooldown) {
        this.id = id;
        this.name = name;
        this.damage = damage;
        this.reach = reach;
        this.pierce = pierce;
        this.twoHanded = twoHanded;
        this.sweep = sweep;
        this.throwable = throwable;
        this.throwDamage = throwDamage;
        this.throwSpeed = throwSpeed;
        this.throwCooldown = throwCooldown;
        this.brace = brace;
        this.braceDamage = braceDamage;
        this.braceCooldown = braceCooldown;
    }
}
