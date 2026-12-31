package com.brasil57.api.seed;

import com.brasil57.domain.PartType;
import com.brasil57.infrastructure.repository.PartTypeRepository;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class PartTypeSeed {
    public static final String AWAITING_SUPPLIER = "aguardando dados do fornecedor";
    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");
    private static final Pattern EDGE_HYPHENS = Pattern.compile("^-|-$");

    private record GroupDef(String group, String image) {}

    private static final GroupDef[] GROUPS = {
            new GroupDef("Filtros", "/demo-parts/oil-filter.jpg"),
            new GroupDef("Freios", "/demo-parts/brake-pad.jpg"),
            new GroupDef("Suspensão e direção", "/demo-parts/shock.jpg"),
            new GroupDef("Motor", "/demo-parts/belt.jpg"),
            new GroupDef("Elétrica e ignição", "/demo-parts/spark-plug.jpg"),
            new GroupDef("Arrefecimento", "/demo-parts/radiator.jpg"),
            new GroupDef("Transmissão e embreagem", "/demo-parts/clutch.jpg"),
            new GroupDef("Iluminação e visibilidade", "/demo-parts/lamp.jpg"),
            new GroupDef("Combustível e escape", "/demo-parts/fuel-pump.jpg"),
            new GroupDef("Manutenção e outros", "/demo-parts/wiper.jpg")
    };

    private static final String[][] NAMES = {
            {"filtro de óleo", "filtro de ar do motor", "filtro de combustível", "filtro de cabine", "filtro de transmissão", "filtro do respiro do cárter", "separador de água do diesel", "filtro de direção hidráulica", "filtro de ar secundário", "filtro de óleo do câmbio CVT"},
            {"pastilha de freio dianteira", "pastilha de freio traseira", "disco de freio dianteiro", "disco de freio traseiro", "sapata de freio", "tambor de freio", "cilindro mestre de freio", "cilindro de roda", "flexível de freio", "fluido de freio"},
            {"amortecedor dianteiro", "amortecedor traseiro", "kit batente do amortecedor", "coxim do amortecedor", "bieleta", "pivô de suspensão", "bandeja de suspensão", "bucha da bandeja", "terminal de direção", "barra axial"},
            {"correia dentada", "kit de correia dentada", "correia de acessórios", "tensor da correia", "junta do cabeçote", "junta da tampa de válvulas", "coxim do motor", "bomba de óleo", "retentor do virabrequim", "corrente de comando"},
            {"bateria automotiva", "vela de ignição", "bobina de ignição", "cabo de vela", "alternador", "motor de partida", "sensor de rotação", "sensor de fase", "sonda lambda", "fusível automotivo"},
            {"radiador", "bomba d’água", "reservatório de expansão", "tampa do reservatório", "mangueira superior do radiador", "mangueira inferior do radiador", "eletroventilador", "sensor de temperatura", "válvula termostática", "aditivo de arrefecimento"},
            {"kit de embreagem", "platô de embreagem", "disco de embreagem", "rolamento de embreagem", "cilindro mestre da embreagem", "atuador da embreagem", "semieixo", "junta homocinética", "coifa da homocinética", "óleo de transmissão"},
            {"farol dianteiro", "lanterna traseira", "lâmpada de farol", "lâmpada de seta", "palheta dianteira", "palheta traseira", "máquina do vidro elétrico", "interruptor do vidro elétrico", "retrovisor externo", "buzina"},
            {"bomba de combustível", "bico injetor", "corpo de borboleta", "regulador de pressão de combustível", "sensor MAP", "sensor MAF", "catalisador", "silenciador do escapamento", "tubo do escapamento", "abraçadeira do escapamento"},
            {"óleo de motor", "fluido de direção hidráulica", "líquido do limpador de para-brisa", "rolamento de roda", "cubo de roda", "coxim do câmbio", "correia do alternador", "tampa de combustível", "chave de roda", "macaco automotivo"}
    };

    private final PartTypeRepository repository;

    public PartTypeSeed(PartTypeRepository repository) {
        this.repository = repository;
    }

    public static List<PartType> initialTypes() {
        List<PartType> list = new ArrayList<>(100);
        for (int i = 0; i < GROUPS.length; i++) {
            GroupDef g = GROUPS[i];
            String groupSlug = slug(g.group());
            for (String name : NAMES[i]) {
                String s = slug(name);
                PartType pt = new PartType();
                pt.setId(stableId(s));
                pt.setName(name);
                pt.setSlug(s);
                pt.setGroup(g.group());
                pt.setGroupSlug(groupSlug);
                pt.setStatus(AWAITING_SUPPLIER);
                pt.setImageUrl(imageFor(name, g.image()));
                list.add(pt);
            }
        }
        return list;
    }

    @Transactional
    public void ensure() {
        Set<UUID> existing = new HashSet<>();
        for (PartType pt : repository.findAll()) {
            existing.add(pt.getId());
        }
        List<PartType> toAdd = new ArrayList<>();
        for (PartType pt : initialTypes()) {
            if (!existing.contains(pt.getId())) {
                toAdd.add(pt);
            }
        }
        if (!toAdd.isEmpty()) {
            repository.saveAllAndFlush(toAdd);
        }
    }

    public static String slug(String text) {
        if (text == null) return "";
        String normalized = Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        StringBuilder plain = new StringBuilder(normalized.length());
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (Character.getType(c) != Character.NON_SPACING_MARK) {
                plain.append(c == '’' ? '-' : c);
            }
        }
        String replaced = NON_ALNUM.matcher(plain.toString()).replaceAll("-");
        return EDGE_HYPHENS.matcher(replaced).replaceAll("");
    }

    private static String imageFor(String name, String groupImage) {
        return switch (name) {
            case "bateria automotiva" -> "/demo-parts/battery.jpg";
            case "alternador" -> "/demo-parts/alternator.jpg";
            case "bomba d’água" -> "/demo-parts/water-pump.jpg";
            case "disco de freio dianteiro", "disco de freio traseiro" -> "/demo-parts/brake-disc.jpg";
            case "farol dianteiro" -> "/demo-parts/headlamp.jpg";
            case "bomba de combustível" -> "/demo-parts/fuel-pump.jpg";
            case "silenciador do escapamento", "tubo do escapamento", "abraçadeira do escapamento" -> "/demo-parts/exhaust.jpg";
            case "palheta dianteira", "palheta traseira" -> "/demo-parts/wiper.jpg";
            case "rolamento de roda", "cubo de roda" -> "/demo-parts/wheel-hub.jpg";
            default -> groupImage;
        };
    }

    /**
     * Exact byte layout parity with .NET's new Guid(SHA256.HashData(...)[..16])
     * (little-endian for first 3 components, big-endian for last 8 bytes).
     */
    public static UUID stableId(String slug) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(("57brasil:part-type:" + slug).getBytes(StandardCharsets.UTF_8));
            byte[] b = new byte[16];
            // .NET Guid(byte[]) swaps first 4 bytes, next 2 bytes, next 2 bytes
            b[0] = hash[3]; b[1] = hash[2]; b[2] = hash[1]; b[3] = hash[0];
            b[4] = hash[5]; b[5] = hash[4];
            b[6] = hash[7]; b[7] = hash[6];
            System.arraycopy(hash, 8, b, 8, 8);
            ByteBuffer bb = ByteBuffer.wrap(b);
            return new UUID(bb.getLong(), bb.getLong());
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
