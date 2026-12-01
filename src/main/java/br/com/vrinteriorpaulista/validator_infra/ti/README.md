# TI Interna

Inventário e patrimônio dos computadores, monitores, periféricos e impressoras da empresa. A fonte oficial é o
GLPI 11, lido pela REST API legada (`apirest.php`).

O portal grava no GLPI:
- o patrimônio (`otherserial`), o estado e a aquisição (infocom e fornecedor);
- os periféricos cadastrados à mão e a ligação deles aos computadores.

No schema `ti` o portal guarda só o que o GLPI não tem: mesas, salas, responsável por item, a auditoria das
alterações e o estado dos alertas já avisados no Discord.

Sem `GLPI_URL`, `GLPI_APP_TOKEN` e `GLPI_USER_TOKEN`, o módulo fica desligado e os endpoints respondem 503. Só os
perfis ADMIN e DIRETORIA acessam o módulo.

## O que fica oculto

O agente do GLPI cria itens que não são bens. Eles não são apagados no GLPI: vão para `ocultos`, com contagem, e
aparecem com `incluirOcultos=true`. Também não contam na tela Patrimônio, nos totais, nos alertas nem nas
etiquetas.

| Motivo (`motivoOculto`) | Regra |
|---|---|
| `ruído do agente` | Periférico do agente com nome em `app.ti.perifericos-ignorar`: leitor de cartão, hub USB, *USB Composite Device*, celular em MTP. Um cadastro manual nunca fica oculto. |
| `tela do notebook` | Monitor ligado a um computador do tipo Notebook, com fabricante em `app.ti.monitores.paineis-embutidos` (BOE, AUO, LG Display...) e série vazia ou só de zeros. É a tela embutida, não um monitor. |

Um celular em MTP nunca vira patrimônio: o editor recusa com 400.

## Monitores sem número de série

Quando um monitor externo vem com a série vazia ou só de zeros, a lista marca `serieNaoInformada=true` e os alertas
ganham `MONITOR_SEM_SERIE` ("Monitor sem número de série: confira a etiqueta"). O alerta some quando a série é
preenchida pelo editor (`PUT /api/ti/perifericos/{id}?itemtype=Monitor` com `{"serie": "..."}`).

**Limitação do agente, vista no ambiente real:** o agente identifica o monitor pela série. Dois monitores com a
mesma série zerada viram **um só item** no GLPI. Num notebook, a tela embutida BOE e um SKG MK241Y externo
apareceram como um único monitor. O portal não tem como separar os dois.

O caminho, nesses casos:

1. Cadastre o monitor externo à mão: `POST /api/ti/perifericos` com `"tipo": "monitor"`, a série da etiqueta e o
   `computadorId`.
2. Deixe o item do agente como está: se ele cair na regra da tela do notebook, já fica oculto.

O cadastro manual não é tocado pelo inventário (`is_dynamic=0`).

## Etiquetas com QR

`GET /api/ti/etiquetas.pdf` gera folhas A4 com 3 x 7 etiquetas de 63,5 x 38,1 mm (Pimaco A4363/6180). Cada
etiqueta tem um QR à esquerda e, à direita:
- o patrimônio em destaque, ou "SEM PATRIMÔNIO";
- o nome, o tipo e a série;
- "VR Interior Paulista" (`app.ti.empresa`).

O QR aponta para `{app.portal-url}/ti/item/{tipo}/{id}`, com `PORTAL_URL` no `prod.env`.

Se a impressão sair deslocada, ajuste as margens em `app.ti.etiquetas.*` (em mm).

## Termo de responsabilidade

`GET /api/ti/itens/{tipo}/{id}/termo.pdf` gera o termo no timbrado sem endereço (`relatorios/timbrado-vrip.jpg`), com:
- "Empresa: razão social · CNPJ" abaixo do título;
- o responsável, com CPF ou CNPJ (o documento completo só aparece aqui) e o vínculo;
- os bens: o item e, num computador, os periféricos ligados a ele que não estão ocultos;
- o texto padrão;
- "Limeira, dd de mês de aaaa" (`EMPRESA_CIDADE`, ou `app.ti.termo.cidade`) e as assinaturas;
- um rodapé de texto no lugar do endereço do timbrado antigo: endereço à esquerda, telefone e site à direita.

Os dados da empresa vêm de `EMPRESA_RAZAO_SOCIAL`, `EMPRESA_CNPJ`, `EMPRESA_ENDERECO`, `EMPRESA_CIDADE`,
`EMPRESA_TELEFONE` e `EMPRESA_SITE` (`app.ti.empresa.*`). Campo vazio não aparece.

Sem responsável ou sem o vínculo dele (CLT, PJ, ESTAGIO, OUTRO), a resposta é 400. Cada termo gerado fica na auditoria do item.

O texto padrão está em `src/main/resources/relatorios/termo-texto.txt`. Para trocar sem gerar outra imagem, aponte
`app.ti.termo.texto` para um arquivo fora do jar (`file:/app/termo-texto.txt`), que é lido a cada termo.
Placeholders: `{responsavel}`, `{documento_frase}` ("inscrito(a) no CPF sob o nº ..., ", vazio sem documento),
`{vinculo}` (por extenso), `{empresa}` (razão social), `{empresa_cnpj}` e `{empresa_endereco}`. Um placeholder
desconhecido fica no PDF como texto, para o erro aparecer.

## Responsável: documento e vínculo

O `PUT /api/ti/itens/{tipo}/{id}/patrimonio` aceita `responsavelDocumento` (CPF ou CNPJ, com ou sem pontuação,
dígito verificador conferido; 400 se inválido) e `responsavelVinculo` (`CLT`, `PJ`, `ESTAGIO`, `OUTRO`). Ausente não
muda, null apaga. No banco fica só com os dígitos; na API, no CSV e na auditoria sai mascarado
(`***.456.789-**`, `**.345.678/0001-**`), com `documentoTipo` (CPF ou CNPJ).

## Notebook coletado na dock

Se o agente coletou o notebook encaixado na dock, o GLPI grava o tipo do acessório (Docking Station, Port
Replicator, Expansion Chassis). Esses tipos (`app.ti.computador-tipos-notebook`) viram `Notebook`, e o tipo do GLPI
fica em `tipoOriginal`.

## Permissões de leitura no GLPI

Quando o GLPI responde `ERROR_RIGHT_MISSING`, o portal abre uma sessão nova e tenta de novo uma vez (o GLPI fixa os
direitos do perfil ao abrir a sessão; assim, um direito dado depois vale sem reiniciar o backend). Se negar de novo
uma leitura (estados, fornecedores, tipos de periférico...), a resposta é 403: "O usuário do portal no GLPI não tem
permissão para ler os estados. Confira o perfil Portal no GLPI". Nas telas que juntam vários dados, a parte negada
fica de fora, como quando o GLPI está fora do ar.

## Alertas no Discord

A cada 30 minutos (`app.ti.discord.intervalo`), e só com o GLPI disponível, o backend compara os alertas de agora com
os já avisados, guardados em `ti.alerta_enviado`. Ele manda uma mensagem com o que apareceu e o que resolveu:

```
🖥️ TI Interna · NOTE FINANCEIRO 01: Disco cheio: C: 93%
✅ TI Interna · NOTE FINANCEIRO 01: disco cheio resolvido
```

- Usa o mesmo webhook do monitoramento (`DISCORD_WEBHOOK_URL`).
- Liga e desliga em `app.ti.discord.ativo`.
- Os tipos que avisam ficam em `app.ti.discord.tipos`. Por padrão: disco cheio, sem coleta, garantia, software
  proibido e monitor sem série. Sem patrimônio fica de fora.
- Na primeira execução, ele só registra o estado atual, sem enviar nada.
- Com o GLPI fora do ar, ele não faz nada, para a falta de dados não virar "resolvido".
