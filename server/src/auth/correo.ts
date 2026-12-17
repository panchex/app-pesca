// Adaptador de correo transaccional. Proveedor por CORREO_PROVEEDOR: 'resend' o 'consola' (desarrollo).
// La clave del proveedor va en CORREO_API_KEY (variable de entorno, nunca en el repo).
export interface Mensaje { para: string; asunto: string; texto: string }

export async function enviar(m: Mensaje): Promise<void> {
  const proveedor = process.env.CORREO_PROVEEDOR ?? 'consola';
  if (proveedor === 'consola') {
    console.log(`[correo] a ${m.para}: ${m.asunto}`); // no se imprime el texto: lleva el código
    return;
  }
  if (proveedor === 'resend') {
    const r = await fetch('https://api.resend.com/emails', {
      method: 'POST',
      headers: { Authorization: `Bearer ${process.env.CORREO_API_KEY}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ from: process.env.CORREO_REMITENTE, to: [m.para], subject: m.asunto, text: m.texto }),
    });
    if (!r.ok) throw new Error(`resend ${r.status}`);
    return;
  }
  throw new Error(`proveedor de correo desconocido: ${proveedor}`);
}
