import { config } from './config.js';

const esc = (s) => s.replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
const page = (title, body) => `<!doctype html><html lang="pt-BR"><meta charset="utf-8"><meta name="viewport" content="width=device-width">
<title>${title === 'ChamaJá' ? title : `${title} | ChamaJá`}</title><style>body{font:16px/1.6 system-ui;max-width:720px;margin:40px auto;padding:0 20px;color:#16132b}h1{color:#6040c8}h2{margin-top:2em;font-size:1.15em}</style>
<h1>${title}</h1>${body}</html>`;
const contact = () => (config.privacyEmail ? `<a href="mailto:${esc(config.privacyEmail)}">${esc(config.privacyEmail)}</a>` : 'o suporte da plataforma');

// Modelos iniciais: revise com um advogado antes de publicar.
export const privacyPage = () => page('Política de privacidade', `
<p>Esta política explica como ${esc(config.companyName)} trata dados pessoais no aplicativo ChamaJá, conforme a Lei Geral de Proteção de Dados (Lei 13.709/2018).</p>
<h2>Dados que coletamos</h2><ul>
<li>Cadastro: nome, e-mail, telefone e senha, guardada somente como hash.</li>
<li>Profissionais: CPF ou CNPJ, endereço, descrição, serviços, preços e fotos.</li>
<li>Uso: solicitações, orçamentos, mensagens, fotos enviadas e avaliações.</li>
<li>Localização do cliente: usada só com sua permissão para ordenar profissionais por distância. Não é gravada no servidor.</li>
<li>Identificador do aparelho para notificações, quando ativadas.</li></ul>
<h2>Para que usamos</h2><p>Para executar o serviço que você pediu, proteger a plataforma contra fraude e cumprir obrigações legais. Não vendemos dados pessoais.</p>
<h2>O que outras pessoas veem</h2><ul>
<li>Clientes veem nome, foto, telefone, serviços, avaliações e localização aproximada do profissional. CPF, CNPJ e endereço não são exibidos.</li>
<li>O profissional vê o endereço do serviço na solicitação e recebe o telefone do cliente quando o orçamento é aceito.</li>
<li>Nas avaliações aparecem seu primeiro nome, a inicial do sobrenome e sua foto.</li></ul>
<h2>Fornecedores</h2><p>O mapa é fornecido pelo OpenFreeMap, com dados do OpenStreetMap: ao abri-lo, o aparelho solicita as imagens da área exibida e o serviço recebe seu endereço IP. Usamos também Firebase Cloud Messaging e Login com Google, quando ativados, além de provedores de hospedagem e de e-mail.</p>
<h2>Seus direitos</h2><p>No aplicativo, em Perfil, você pode corrigir dados, exportar uma cópia e excluir a conta. Para outros pedidos, fale com ${contact()}.</p>
<h2>Retenção</h2><p>Ao excluir a conta, apagamos dados pessoais, mensagens e fotos. Registros de serviços e de segurança ficam sem identificação pessoal direta.</p>`);

export const termsPage = () => page('Termos de uso', `
<p>O ChamaJá conecta clientes a profissionais autônomos. O serviço é contratado diretamente entre as duas partes.</p>
<h2>Contas</h2><p>Você precisa ter 18 anos ou mais, informar dados verdadeiros e manter sua senha em segredo.</p>
<h2>Profissionais</h2><p>O profissional responde pela qualidade, pelos preços e pelas licenças exigidas para sua atividade. O cadastro passa por análise e pode ser recusado ou suspenso.</p>
<h2>Pagamentos</h2><p>O aplicativo não processa pagamentos. Combine valores e forma de pagamento diretamente com o profissional.</p>
<h2>Conduta</h2><p>Não são permitidos conteúdo ofensivo, fraude, avaliações falsas ou assédio. Denuncie pelo perfil ou pela solicitação.</p>
<h2>Contato</h2><p>Fale com ${contact()}.</p>`);

export const deletionPage = () => page('Excluir conta', `
<p>No aplicativo ChamaJá, abra <b>Perfil</b>, toque em <b>Excluir minha conta</b> e confirme com sua senha.</p>
<p>São apagados nome, e-mail, telefone, documento, endereço, fotos, mensagens e sessões. Solicitações abertas são canceladas. O histórico de serviços e os registros de segurança permanecem sem seus dados pessoais.</p>
<p>Não consegue entrar no aplicativo? Fale com ${contact()}.</p>`);

/** Página inicial pública: apresenta o app e leva às políticas (exigido pelo Google para o login). */
export const homePage = () => page('ChamaJá', `
<p><b>Encontre o profissional ideal perto de você.</b> O ChamaJá é um aplicativo Android que conecta clientes a profissionais autônomos da sua região: eletricistas, encanadores, pintores, pedreiros, diaristas e outros.</p>
<h2>Para clientes</h2><ul>
<li>Veja no mapa os profissionais próximos, com avaliações, serviços e preços.</li>
<li>Peça orçamentos com fotos, converse pelo chat e acompanhe cada contratação.</li>
<li>Avalie o serviço ao final.</li></ul>
<h2>Para profissionais</h2><ul>
<li>Cadastre seus serviços, área de atendimento e disponibilidade.</li>
<li>Receba pedidos, envie orçamentos e acompanhe seus resultados.</li></ul>
<h2>Informações</h2><ul>
<li><a href="/privacidade">Política de privacidade</a></li>
<li><a href="/termos">Termos de uso</a></li>
<li><a href="/excluir-conta">Como excluir sua conta</a></li></ul>
<p>Contato: ${contact()}.</p>`);
