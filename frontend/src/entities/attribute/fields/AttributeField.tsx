import { BooleanAttributeField } from './BooleanAttributeField';
import { DictionaryAttributeField } from './DictionaryAttributeField';
import { MultiValueField } from './MultiValueField';
import { NumberAttributeField } from './NumberAttributeField';
import { TextAttributeField } from './TextAttributeField';
import type { AttributeFieldProps } from './types';

/** Picks the input for an attribute definition. Multivalued BOOLEAN is edited as a single value. */
export function AttributeField(props: AttributeFieldProps) {
  const { type, multiValued } = props.definition;
  switch (type) {
    case 'TEXT':
      return multiValued ? <MultiValueField {...props} /> : <TextAttributeField {...props} />;
    case 'NUMBER':
      return multiValued ? <MultiValueField {...props} /> : <NumberAttributeField {...props} />;
    case 'BOOLEAN':
      return <BooleanAttributeField {...props} />;
    case 'DICTIONARY':
      return <DictionaryAttributeField {...props} />;
  }
}
