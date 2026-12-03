Deno.serve(async (request) => {
  if (request.method !== "GET") return new Response(null, { status: 405 });

  const authorization = request.headers.get("Authorization");
  const authUrl = Deno.env.get("SUPABASE_URL");
  const apikey = request.headers.get("apikey") ?? Deno.env.get("SUPABASE_ANON_KEY");
  if (!authorization?.startsWith("Bearer ")) return new Response(null, { status: 401 });
  if (!authUrl || !apikey) return new Response(null, { status: 503 });

  const user = await fetch(`${authUrl}/auth/v1/user`, { headers: { authorization, apikey } });
  if (!user.ok) return new Response(null, { status: 401 });
  return Response.json({ service: "foundation-health", data: "synthetic" });
});
