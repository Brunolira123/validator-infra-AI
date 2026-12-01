# TI Interna

Inventário e patrimônio dos computadores, monitores, periféricos e impressoras da empresa. A fonte oficial é o
GLPI 11, lido pela REST API legada (`apirest.php`).

O portal grava no GLPI:
- o patrimônio (`otherserial`), o estado e a aquisição (infocom e fornecedor);
- os periféricos cadastrados à mão e a ligação deles aos computadores.

No schema `ti` o portal guarda só o que o GLPI não tem: mesas, departamentos, colaboradores, o responsável por
item, os termos gerados, a auditoria das alterações e o estado dos alertas já avisados no Discord.

O GLPI é alterado também no desligamento de um colaborador, quando os itens dele vão para o estoque: o estado
deles passa a ser `app.ti.estado-estoque` (Estoque).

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

Sem responsável ou sem o vínculo dele (CLT, PJ, ESTAGIO, OUTRO), a resposta é 400. Cada termo gerado fica na
auditoria do item e no histórico de termos do colaborador (`ti.termo`, com os itens do termo).

`GET /api/ti/colaboradores/{id}/termo.pdf` gera um termo só com todos os itens do colaborador: os dele e os
periféricos ligados aos computadores dele. O termo mostra o departamento.

Desde a 1.14.1 o PDF de cada termo gerado fica guardado em `ti.termo_arquivo` (bytes, SHA-256, tamanho e o nome do
arquivo). `GET /api/ti/termos/{id}.pdf` devolve exatamente esse arquivo, com o nome original no
`Content-Disposition`. No histórico (`termos[]` do colaborador), `arquivado` diz se há PDF guardado; os termos
gerados antes da 1.14.1 aparecem com `false` e respondem 404.

O texto padrão está em `src/main/resources/relatorios/termo-texto.txt`. Para trocar sem gerar outra imagem, aponte
`app.ti.termo.texto` para um arquivo fora do jar (`file:/app/termo-texto.txt`), que é lido a cada termo.
Placeholders: `{responsavel}`, `{documento_frase}` ("inscrito(a) no CPF sob o nº ..., ", vazio sem documento),
`{vinculo}` (por extenso), `{empresa}` (razão social), `{empresa_cnpj}` e `{empresa_endereco}`. Um placeholder
desconhecido fica no PDF como texto, para o erro aparecer.

## Colaboradores

`ti.colaborador` guarda as pessoas: nome, cargo, departamento, e-mail, telefone, WhatsApp, ramal, vínculo
(`CLT`, `PJ`, `ESTAGIO`, `OUTRO`), documento (CPF ou CNPJ, dígito verificador conferido, só os dígitos no banco),
início, ativo, data de desligamento e observação. `ti.responsavel` aponta para o colaborador (`colaborador_id`) e
mantém `desde` e `observacao` por item.

Na subida, a migração cria um colaborador para cada nome distinto de `ti.responsavel` (sem diferença de maiúsculas
e espaços), com o documento e o vínculo que estavam lá. A coluna `nome` antiga fica, só para leitura, nesta versão.

O documento sai sempre mascarado (`***.456.789-**`, `**.345.678/0001-**`), com `documentoTipo`; o completo só
aparece no termo. As mudanças de cadastro ficam na auditoria (`itemtype` `Colaborador`), com o documento mascarado.

No editor de patrimônio, `colaboradorId` escolhe o colaborador. O texto `responsavel` continua aceito: se não houver
colaborador com esse nome, ele é criado. `responsavelDocumento` e `responsavelVinculo` são gravados no colaborador.

`PUT /api/ti/colaboradores/{id}` funciona como o PUT de patrimônio: campo ausente não muda, `null` explícito (ou
texto vazio) apaga. `nome` não pode ser apagado e `ativo` ausente ou null não muda.

`DELETE /api/ti/colaboradores/{id}` só apaga quem não tem itens (409 "Devolva ou transfira os N itens antes").
`POST /api/ti/colaboradores/{id}/desligar` com `{ "data": "2026-12-01", "destinoItens": "ESTOQUE" | colaboradorId }`
marca o colaborador como desligado e transfere os itens para outro colaborador ativo ou libera para o estoque (sem
responsável e com o estado Estoque no GLPI). Cada passo vai para a auditoria. Se o GLPI falhar no meio, o
colaborador continua ativo, com os itens que faltam, para tentar de novo.

## Departamentos

As salas da 1.13 viraram departamentos (`/api/ti/departamentos`; `/api/ti/salas` responde igual nesta versão).
Na primeira subida sem departamentos, o portal cria Suporte, Implantação, Comercial, Diretoria e Estagiários (3 em
cima, 2 embaixo, ocupando a planta). Isso acontece uma vez só (`ti.parametro`): apagados, eles não voltam.

O departamento de um item, nesta ordem:
1. o departamento do colaborador responsável (`origem: COLABORADOR`);
2. o definido no item com `PUT /api/ti/itens/{tipo}/{id}/departamento` (`ti.item_departamento`, `origem: ITEM`);
3. sem departamento (`departamento` ausente; "Sem departamento" no CSV e no resumo).

Periférico ligado a um computador segue o computador. O PUT no item responde 409 quando o departamento vem do
colaborador ("O departamento vem do colaborador X; mude no cadastro dele") ou do computador.

## Ficha: volumes, processador e softwares

- `discos` traz só os volumes monitorados (com letra, a partir de 2 GB) e os da nuvem; recuperação, DELLSUPPORT e
  partições sem letra vão para `discosSistema`.
- `hardware.processador.modeloCurto`: "Intel(R) Core(TM) i5-8265U CPU @ 1.60GHz" vira "Core i5-8265U".
- Grupos de software (`app.ti.softwares-grupos`): runtimes, redistribuíveis, SDKs, KBs, WebView e afins vão para
  `Componentes`, ocultos por padrão; categoria de sistema ou atualização também. `Desenvolvimento` só com as
  ferramentas (IntelliJ, VS Code, Visual Studio, Git, Docker Desktop, Node.js, Python, JDK, Postman, Android Studio).
- `contagemPorGrupo` não conta Componentes nem Drivers; `gruposQueImportam` dá a ordem da tela.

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
