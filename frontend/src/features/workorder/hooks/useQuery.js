import { useEffect, useState } from 'react';
import { message } from '../utils/errors';

export function useQuery(key, load) {
    const [result, setResult] = useState({ key: null, data: null, error: '', loading: true });
    const [rev, setRev] = useState(0);
    useEffect(() => { const c = new AbortController(); setResult({ key, data: null, error: '', loading: true }); Promise.resolve().then(() => load(c.signal)).then(data => { if (!c.signal.aborted)
        setResult({ key, data, error: '', loading: false }); }).catch(e => { if (!c.signal.aborted)
        setResult({ key, data: null, error: message(e), loading: false }); }); return () => c.abort(); }, [key, rev]);
    return { ...(result.key === key ? result : { data: null, error: '', loading: true }), reload: () => setRev(v => v + 1) };
}
