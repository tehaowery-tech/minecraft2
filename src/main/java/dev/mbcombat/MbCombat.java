package dev.mbcombat;

import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class MbCombat extends JavaPlugin {
    /** Межі власної чутливості, яку гравець може задати командою. */
    private static final double MIN_SENSITIVITY = 0.01;
    private static final double MAX_SENSITIVITY = 0.30;

    private Settings settings;
    private Hud hud;
    private PlayerData data;
    private final Map<UUID, AimState> states = new HashMap<>();
    private long tick;
    private NamespacedKey weaponKey;
    private NamespacedKey specKey;
    private final Map<String, WeaponType> specCache = new HashMap<>();
    private final Map<UUID, WeaponSpec> drafts = new HashMap<>();
    private static final UUID DAMAGE_UUID = UUID.fromString("6d0b4f10-3c5e-4f0a-9d53-0a6b1f8e1001");
    private static final UUID SPEED_UUID = UUID.fromString("6d0b4f10-3c5e-4f0a-9d53-0a6b1f8e1002");

    @Override
    public void onEnable() {
        saveDefaultConfig();
        weaponKey = new NamespacedKey(this, "weapon");
        specKey = new NamespacedKey(this, "spec");
        settings = new Settings(getConfig());
        hud = new Hud(this);
        data = new PlayerData(this);

        Bukkit.getPluginManager().registerEvents(new CombatListener(this), this);
        Bukkit.getPluginManager().registerEvents(new WeaponMenu(this), this);
        Bukkit.getScheduler().runTaskTimer(this, this::tickAll, 1L, 1L);
    }

    @Override
    public void onDisable() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            AimState st = states.get(p.getUniqueId());
            if (st != null && st.hudShown) hud.hide(p);
        }
        states.clear();
        if (data != null) data.save();
    }

    public Settings settings() {
        return settings;
    }

    public long currentTick() {
        return tick;
    }

    public AimState state(Player p) {
        return states.computeIfAbsent(p.getUniqueId(), k -> {
            AimState st = new AimState();
            st.sensitivityOverride = data.sensitivity(k);
            return st;
        });
    }

    /** Тип зброї, виданий предмету командою /mbcombat weapon (або null). */
    public WeaponType weaponOf(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        var pdc = item.getItemMeta().getPersistentDataContainer();
        String spec = pdc.get(specKey, PersistentDataType.STRING);
        if (spec != null) {
            if (specCache.size() > 512) specCache.clear();
            return specCache.computeIfAbsent(spec, k -> WeaponSpec.parse(k).toType());
        }
        String id = pdc.get(weaponKey, PersistentDataType.STRING);
        return id == null ? null : settings.weapons.get(id);
    }

    public WeaponSpec draft(Player p) {
        return drafts.computeIfAbsent(p.getUniqueId(), k -> new WeaponSpec());
    }

    public void setDraft(Player p, WeaponSpec spec) {
        drafts.put(p.getUniqueId(), spec);
    }

    /** Власна зброя з предмета (або null, якщо це не предмет, створений меню). */
    public WeaponSpec specOf(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        String text = item.getItemMeta().getPersistentDataContainer().get(specKey, PersistentDataType.STRING);
        if (text == null) return null;
        WeaponSpec spec = WeaponSpec.parse(text);
        ItemMeta meta = item.getItemMeta();
        if (meta.hasDisplayName()) {
            spec.name = LegacyComponentSerializer.legacyAmpersand().serialize(meta.displayName());
        }
        return spec;
    }

    /** Робить із предмета власну зброю: модель, назва, шкода, швидкість, опис. Предмет стає базовим матеріалом. */
    public ItemStack applySpec(ItemStack item, WeaponSpec sp) {
        item.setType(settings.weaponBaseMaterial);
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().remove(weaponKey);
        meta.getPersistentDataContainer().set(specKey, PersistentDataType.STRING, sp.serialize());
        meta.setCustomModelData(WeaponSpec.MODEL_BASE + Math.max(1, Math.min(WeaponSpec.TEXTURES, sp.model)));
        meta.displayName(LegacyComponentSerializer.legacyAmpersand().deserialize(sp.name)
                .decoration(TextDecoration.ITALIC, false));
        meta.removeAttributeModifier(org.bukkit.attribute.Attribute.GENERIC_ATTACK_DAMAGE);
        meta.removeAttributeModifier(org.bukkit.attribute.Attribute.GENERIC_ATTACK_SPEED);
        meta.addAttributeModifier(org.bukkit.attribute.Attribute.GENERIC_ATTACK_DAMAGE, new AttributeModifier(
                DAMAGE_UUID, "mbcombat.damage", sp.damage - 1.0, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlot.HAND));
        meta.addAttributeModifier(org.bukkit.attribute.Attribute.GENERIC_ATTACK_SPEED, new AttributeModifier(
                SPEED_UUID, "mbcombat.speed", sp.speed - 4.0, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlot.HAND));
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);

        List<String> lore = new ArrayList<>();
        lore.add("§7Тип атаки: §f" + (sp.sweep ? "рубаюча (дуга)" : "колюча (випад)"));
        lore.add("§7Шкода: §f" + fmt(sp.damage) + "  §7Швидкість: §f" + fmt(sp.speed));
        lore.add("§7Дальність: §f" + fmt(sp.reach) + (sp.pierce > 0 ? "  §7Пробиття броні: §f" + Math.round(sp.pierce * 100) + "%" : ""));
        if (sp.twoHanded) lore.add("§7Двуручна");
        if (sp.brace) lore.add("§7Удар розбігу (ПКМ): §fx" + fmt(sp.braceDamage) + ", перезарядка " + fmt(sp.braceCooldown / 20.0) + " с");
        if (sp.throwable) lore.add("§7Метальна (ПКМ): §f" + fmt(sp.throwDamage) + " шкоди, перезарядка " + fmt(sp.throwCooldown / 20.0) + " с");
        meta.setLore(lore);
        item.setItemMeta(meta);
        return item;
    }

    /** Зброя: або предмет із виданим типом, або матеріал із weapon-suffixes. */
    public boolean isWeapon(ItemStack item) {
        if (item == null) return false;
        return weaponOf(item) != null || settings.isWeapon(item.getType());
    }

    public boolean isActive(Player p) {
        return !data.isDisabled(p.getUniqueId());
    }

    public void forget(Player p) {
        states.remove(p.getUniqueId());
    }

    private void tickAll() {
        tick++;
        for (Player p : Bukkit.getOnlinePlayers()) {
            AimState st = state(p);

            if (p.isDead() || p.getGameMode() == GameMode.SPECTATOR) {
                st.drawTicks = 0;
                hideHud(p, st);
                continue;
            }

            // приціл відстежуємо завжди, щоб напрямок був актуальний у момент удару
            st.update(p, settings);
            st.trackMotion(p);
            st.cdSample = p.getAttackCooldown();

            PlayerInventory inv = p.getInventory();
            Material main = inv.getItemInMainHand().getType();
            Material off = inv.getItemInOffHand().getType();

            // лук: показуємо приціл, поки тятива натягнута
            boolean bowInHand = main == Material.BOW || (off == Material.BOW && main == Material.AIR);
            boolean drawing = settings.archEnabled && isActive(p)
                    && bowInHand && p.isHandRaised() && !p.isBlocking();
            if (drawing) {
                st.drawTicks++;
                if (settings.archCrosshair && settings.useFont) {
                    double force = Archery.force(st.drawTicks, settings.archFullTicks);
                    int level = Archery.level(settings,
                            Archery.spread(settings, force, st.moveFactor(p), st.drawTicks));
                    if (!st.hudShown || st.shownLevel != level || tick - st.lastHudTick >= settings.refreshTicks) {
                        hud.showCrosshair(p, level);
                        st.hudShown = true;
                        st.shownLevel = level;
                        st.shownSword = null;
                        st.shownShield = null;
                        st.lastHudTick = tick;
                    }
                    continue;
                }
            } else {
                st.drawTicks = 0;
            }

            WeaponType heldType = weaponOf(inv.getItemInMainHand());
            if (heldType != null && heldType.brace && isActive(p)) tickBrace(p, st, heldType);
            if (!isActive(p) || !isWeapon(inv.getItemInMainHand())) {
                hideHud(p, st);
                continue;
            }

            // виставлений спис: приціл як остання стадія прицілу лука; під час перезарядки він
            // розширюється і звужується назад, коли удар знову готовий
            if (heldType != null && heldType.brace && settings.braceIndicator
                    && tick - st.braceUseTick <= settings.braceHoldTicks) {
                int level = 0;
                if (tick < st.braceReadyTick && heldType.braceCooldown > 0) {
                    double left = (st.braceReadyTick - tick) / (double) heldType.braceCooldown;
                    level = (int) Math.round(Math.min(1.0, left) * (Settings.CROSSHAIR_LEVELS - 1));
                }
                if (settings.useFont) {
                    if (!st.hudShown || st.shownLevel != level || tick - st.lastHudTick >= settings.refreshTicks) {
                        hud.showCrosshair(p, level);
                        st.hudShown = true;
                        st.shownLevel = level;
                        st.shownSword = null;
                        st.shownShield = null;
                        st.lastHudTick = tick;
                    }
                } else if (tick - st.lastHudTick >= settings.refreshTicks) {
                    p.sendActionBar(Component.text(level == 0 ? "Спис виставлено" : "Спис перезаряджається",
                            level == 0 ? NamedTextColor.GREEN : NamedTextColor.GRAY));
                    st.lastHudTick = tick;
                }
                continue;
            }

            // під час перезарядки щита його стрілка ховається
            boolean hasShield = off == Material.SHIELD && !(heldType != null && heldType.twoHanded)
                    && tick >= st.shieldReadyTick
                    && tick >= st.shieldBrokenUntil;
            Direction sword = st.direction();
            Direction shield = hasShield ? sword.opposite() : null;

            boolean changed = !st.hudShown || st.shownSword != sword || st.shownShield != shield;
            if (changed || tick - st.lastHudTick >= settings.refreshTicks) {
                hud.show(p, sword, shield);
                st.hudShown = true;
                st.shownSword = sword;
                st.shownShield = shield;
                st.shownLevel = -1;
                st.lastHudTick = tick;
            }
        }
    }

    /**
     * Удар розбігу: зброя виставлена (ПКМ утримується), гравець (або кінь під ним) біжить на ворога,
     * на відстані до braceRange блоків ворога протикає. Шкода росте зі швидкістю, потім перезарядка.
     */
    private void tickBrace(Player p, AimState st, WeaponType w) {
        if (tick - st.braceUseTick > settings.braceHoldTicks) return;   // ПКМ не утримується
        if (tick < st.braceReadyTick) return;
        if (settings.twoHandedRequireFree && w.twoHanded && !p.getInventory().getItemInOffHand().getType().isAir()) return;

        double speed = st.speed();
        if (speed < settings.braceMinSpeed) return;
        double[] mv = st.moveDir();

        boolean mounted = p.getVehicle() instanceof AbstractHorse;
        double range = settings.braceRange + (mounted ? settings.braceMountedRangeBonus : 0.0);

        Location eye = p.getEyeLocation();
        Vector look = eye.getDirection();
        // рухаємось у бік погляду, а не боком чи назад
        double lh = Math.hypot(look.getX(), look.getZ());
        if (lh < 1.0e-6) return;
        double align = (mv[0] * look.getX() + mv[1] * look.getZ()) / lh;
        if (align < 0.6) return;

        RayTraceResult blk = p.getWorld().rayTraceBlocks(eye, look, range, FluidCollisionMode.NEVER, true);
        double max = blk != null && blk.getHitPosition() != null
                ? Math.min(range, blk.getHitPosition().distance(eye.toVector())) : range;
        RayTraceResult hit = p.getWorld().rayTraceEntities(eye, look, max, 0.3, e ->
                e != p && !e.equals(p.getVehicle()) && e instanceof LivingEntity le && !le.isDead()
                        && !le.isInvulnerable() && !p.getPassengers().contains(e)
                        && !(e instanceof Player pl && pl.getGameMode() == GameMode.SPECTATOR));
        if (hit == null || !(hit.getHitEntity() instanceof LivingEntity target)) return;

        double base = p.getAttribute(Attribute.GENERIC_ATTACK_DAMAGE) == null ? 1.0
                : p.getAttribute(Attribute.GENERIC_ATTACK_DAMAGE).getValue();
        double speedMult = Math.min(settings.braceMaxMultiplier, 1.0 + speed * settings.braceSpeedScale);
        double damage = base * w.damage * w.braceDamage * speedMult
                * (mounted ? settings.braceMountedMultiplier : 1.0);

        st.braceReadyTick = tick + w.braceCooldown;
        st.chargeHit = true;
        try {
            target.damage(damage, p);
        } finally {
            st.chargeHit = false;
        }

        // додатковий поштовх уздовж руху
        Vector push = new Vector(mv[0], 0, mv[1]).multiply(settings.braceKnockback * Math.min(2.0, 0.5 + speed * 3.0)).setY(0.15);
        target.setVelocity(target.getVelocity().add(push));

        Location at = target.getLocation().add(0, target.getHeight() * 0.6, 0);
        p.getWorld().spawnParticle(Particle.CRIT, at, 18, 0.2, 0.2, 0.2, 0.4);
        p.getWorld().playSound(at, Sound.ITEM_TRIDENT_HIT, SoundCategory.PLAYERS, settings.soundVolume, 0.7f);
        p.getWorld().playSound(at, Sound.ENTITY_PLAYER_ATTACK_CRIT, SoundCategory.PLAYERS, settings.soundVolume, 0.9f);
        if (settings.braceMessage) {
            p.sendActionBar(Component.text(mounted ? "Удар списом з коня!" : "Удар розбігу!", NamedTextColor.GOLD));
        }
    }

    private void hideHud(Player p, AimState st) {
        if (st.hudShown) {
            hud.hide(p);
            st.hudShown = false;
            st.shownSword = null;
            st.shownShield = null;
            st.shownLevel = -1;
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage("§e/mbcombat <toggle|sensitivity|weapon|weapons|reload>");
            return true;
        }
        switch (args[0].toLowerCase()) {
            case "toggle" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("Тільки для гравців.");
                    return true;
                }
                UUID id = p.getUniqueId();
                boolean nowDisabled = !data.isDisabled(id);
                data.setDisabled(id, nowDisabled); // зберігається і після перезапуску сервера
                if (nowDisabled) {
                    hideHud(p, state(p));
                    p.sendMessage("§cMbCombat вимкнено.");
                } else {
                    p.sendMessage("§aMbCombat увімкнено.");
                }
            }
            case "sensitivity" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("Тільки для гравців.");
                    return true;
                }
                handleSensitivity(p, args);
            }
            case "weapon" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("Тільки для гравців.");
                    return true;
                }
                handleWeapon(p, args);
            }
            case "weapons" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("Тільки для гравців.");
                    return true;
                }
                if (!p.hasPermission("mbcombat.admin")) {
                    p.sendMessage("§cНемає прав.");
                    return true;
                }
                WeaponMenu.open(this, p);
            }
            case "reload" -> {
                if (!sender.hasPermission("mbcombat.admin")) {
                    sender.sendMessage("§cНемає прав.");
                    return true;
                }
                reloadConfig();
                settings = new Settings(getConfig());
                sender.sendMessage("§aКонфіг перезавантажено.");
            }
            default -> sender.sendMessage("§e/mbcombat <toggle|sensitivity|weapon|weapons|reload>");
        }
        return true;
    }

    private static final String LORE_PREFIX = "§7Тип зброї: ";

    /** /mbcombat weapon <тип|none|list>: видає тип зброї предмету в руці. */
    private void handleWeapon(Player p, String[] args) {
        if (!p.hasPermission("mbcombat.admin")) {
            p.sendMessage("§cНемає прав.");
            return;
        }
        if (args.length < 2 || args[1].equalsIgnoreCase("list")) {
            p.sendMessage("§eТипи зброї (/mbcombat weapon <тип>, потримавши предмет у руці):");
            for (WeaponType w : settings.weapons.values()) {
                p.sendMessage("§7- §f" + w.id + " §7(" + w.name + "): шкода x" + fmt(w.damage)
                        + ", дальність " + fmt(w.reach)
                        + (w.twoHanded ? ", дві руки" : "") + (w.throwable ? ", метальна" : ""));
            }
            p.sendMessage("§7/mbcombat weapon none: прибрати тип зброї з предмета");
            return;
        }

        ItemStack item = p.getInventory().getItemInMainHand();
        if (item.getType().isAir()) {
            p.sendMessage("§cВізьміть предмет у руку.");
            return;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            p.sendMessage("§cЦьому предмету не можна видати тип зброї.");
            return;
        }

        String arg = args[1].toLowerCase();
        List<String> lore = meta.getLore() == null ? new ArrayList<>() : new ArrayList<>(meta.getLore());
        lore.removeIf(l -> l.startsWith(LORE_PREFIX));

        if (arg.equals("none") || arg.equals("remove") || arg.equals("clear")) {
            meta.getPersistentDataContainer().remove(weaponKey);
            meta.setLore(lore.isEmpty() ? null : lore);
            item.setItemMeta(meta);
            p.sendMessage("§aТип зброї прибрано з предмета.");
            return;
        }

        WeaponType w = settings.weapons.get(arg);
        if (w == null) {
            p.sendMessage("§cНевідомий тип §f" + arg + "§c. Список: §f/mbcombat weapon list");
            return;
        }
        meta.getPersistentDataContainer().set(weaponKey, PersistentDataType.STRING, w.id);
        lore.add(0, LORE_PREFIX + "§f" + w.name);
        meta.setLore(lore);
        if (!meta.hasDisplayName()) {
            meta.displayName(Component.text(w.name).decoration(TextDecoration.ITALIC, false));
        }
        item.setItemMeta(meta);
        p.sendMessage("§aПредмет тепер: §f" + w.name);
    }

    private void handleSensitivity(Player p, String[] args) {
        UUID id = p.getUniqueId();
        AimState st = state(p);
        double def = settings.sensitivity;

        if (args.length < 2) {
            Double own = data.sensitivity(id);
            p.sendMessage("§eЧутливість стрілки: §f" + fmt(own != null ? own : def)
                    + (own == null ? " §7(стандартна)" : " §7(стандартна: " + fmt(def) + ")"));
            p.sendMessage("§7Більше число = стрілка реагує на менші рухи камери. Діапазон "
                    + fmt(MIN_SENSITIVITY) + "–" + fmt(MAX_SENSITIVITY) + ".");
            p.sendMessage("§7/mbcombat sensitivity <число>  або  /mbcombat sensitivity reset");
            return;
        }

        String arg = args[1].toLowerCase();
        if (arg.equals("reset") || arg.equals("default")) {
            data.setSensitivity(id, null);
            st.sensitivityOverride = null;
            p.sendMessage("§aЧутливість скинуто до стандартної: §f" + fmt(def));
            return;
        }

        double value;
        try {
            value = Double.parseDouble(arg.replace(',', '.'));
        } catch (NumberFormatException ex) {
            p.sendMessage("§cВкажіть число, наприклад §f/mbcombat sensitivity 0.08§c, або §freset§c.");
            return;
        }
        if (!Double.isFinite(value) || value < MIN_SENSITIVITY || value > MAX_SENSITIVITY) {
            p.sendMessage("§cЧутливість має бути від " + fmt(MIN_SENSITIVITY) + " до " + fmt(MAX_SENSITIVITY) + ".");
            return;
        }
        data.setSensitivity(id, value);
        st.sensitivityOverride = value;
        p.sendMessage("§aЧутливість стрілки встановлено: §f" + fmt(value));
    }

    private static String fmt(double v) {
        return String.valueOf(Math.round(v * 1000.0) / 1000.0);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        if (args.length == 1) return List.of("toggle", "sensitivity", "weapon", "weapons", "reload");
        if (args.length == 2 && args[0].equalsIgnoreCase("weapon")) {
            List<String> ids = new ArrayList<>(settings.weapons.keySet());
            ids.add("list");
            ids.add("none");
            return ids;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("sensitivity")) {
            return List.of("reset", "0.03", "0.06", "0.10", "0.15");
        }
        return List.of();
    }
}
