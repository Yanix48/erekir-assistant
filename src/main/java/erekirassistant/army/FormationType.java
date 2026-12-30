package erekirassistant.army;

/** Tactical unit formations tailored for Erekir combat mechanics. */
public enum FormationType {
    LINE_PHALANX(
        "Боевой строй (по ролям)",
        "Танки в первой линии, мехи во второй, корабли на флангах, осадные сзади.",
        "Универсальный строй: танки принимают урон турелей, мехи и ракетоносцы бьют из-за спин."
    ),
    WEDGE_BREACH(
        "Клин / прорыв",
        "Тяжёлые танки (Vanquish/Conquer) в острие клина, быстрые юниты добивают тыл.",
        "Для пролома стен и турелей: тяжёлые танки таранят фронт, авиация заходит в брешь."
    ),
    FLANK_ENVELOPMENT(
        "Фланговый обход",
        "Танки держат центр, мехи (через стены) и корабли обходят с флангов.",
        "Эффективен против укреплений: мехи перешагивают тонкие стены и бьют по генераторам."
    ),
    SIEGE_KITE(
        "Осадный строй и кайтинг",
        "Дальнобойные (Collaris, Quell, Disrupt) держатся вне радиуса турелей и отступают при сближении.",
        "Минимизирует потери: огонь с максимальной дистанции без захода под короткобойные турели."
    ),
    PATROL_INTERCEPT(
        "Заслон / перехват",
        "Полукруглая оборона позиции или узкого прохода с авто-перехватом волн.",
        "Для удержания проходов: отряд встречает врага фронтом и возвращается на позицию."
    );

    public final String title;
    public final String shortDesc;
    public final String tacticalTip;

    FormationType(String title, String shortDesc, String tacticalTip) {
        this.title = title;
        this.shortDesc = shortDesc;
        this.tacticalTip = tacticalTip;
    }
}
