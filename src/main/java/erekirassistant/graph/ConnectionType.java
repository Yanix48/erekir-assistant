package erekirassistant.graph;

/** Transport/utility domain of an infrastructure connection in Erekir. */
public enum ConnectionType {
    ITEM("Предметы"),
    LIQUID("Жидкости"),
    POWER("Энергия"),
    HEAT("Тепло");

    public final String title;

    ConnectionType(String title) {
        this.title = title;
    }
}
