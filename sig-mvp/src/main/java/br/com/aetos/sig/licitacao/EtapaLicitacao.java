package br.com.aetos.sig.licitacao;

/**
 * Etapas do ciclo de compras da Lei 14.133/2021, na ordem. {@code slaDias} e o prazo de referencia usado como limite
 * enquanto o municipio ainda nao tem historico suficiente (ver {@link LicitacaoAnalise}).
 */
public enum EtapaLicitacao {
    DFD("Documento de Formalização da Demanda", "DFD", 5),
    ETP("Estudo Técnico Preliminar", "ETP", 10),
    TERMO_REFERENCIA("Termo de Referência", "Termo de Referência", 10),
    PARECER_JURIDICO("Parecer Jurídico", "Parecer Jurídico", 7),
    EDITAL("Edital e publicação", "Edital", 8),
    JULGAMENTO("Julgamento das propostas", "Julgamento", 10),
    HOMOLOGACAO("Homologação", "Homologação", 5);

    private final String descricao;
    private final String rotulo;
    private final int slaDias;

    EtapaLicitacao(String descricao, String rotulo, int slaDias) {
        this.descricao = descricao;
        this.rotulo = rotulo;
        this.slaDias = slaDias;
    }

    public String descricao() {
        return descricao;
    }

    /** Nome curto, usado nas mensagens ("Travado no Parecer Jurídico"). */
    public String rotulo() {
        return rotulo;
    }

    public int slaDias() {
        return slaDias;
    }

    /** Proxima etapa, ou nulo se esta e a ultima (homologacao). */
    public EtapaLicitacao proxima() {
        EtapaLicitacao[] v = values();
        return ordinal() + 1 < v.length ? v[ordinal() + 1] : null;
    }
}
